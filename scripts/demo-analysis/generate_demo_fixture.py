#!/usr/bin/env python3
"""
YOLO 세그 라벨(txt) → 시연용 고정 분석 결과(report.json / result.json) 생성기.

src/main/resources/demo-analysis/<ViewType>/<LightType>/ 에 FastAPI 응답 형태의 JSON 을 만든다.
DemoFixtureAiAnalysisClient 가 이 JSON 을 FastAPI 응답과 같은 규칙으로 변환한다.

입력(세그 txt): 한 줄에 폴리곤 하나, `class x1 y1 x2 y2 …` (0~1 정규화 좌표).
  class 0 = 치아, 그 외(1, 2 …) = 병변(백색광이면 치석, UV 면 형광 치태).

사용 예:
  python scripts/demo-analysis/generate_demo_fixture.py \
      --zone OUTER_CENTER --light WHITE_LIGHT --seg teeth_seg.txt \
      --sort front --teeth 23,22,21,11,12,13,34,33,32,31,41,42,43,44

  python scripts/demo-analysis/generate_demo_fixture.py \
      --zone UPPER_RIGHT_PREMOLAR --light UV_LIGHT --seg tooth15_plaque_seg.txt \
      --sort y --teeth 16,15,14,13

--sort  치아 폴리곤을 어떤 순서로 세워 --teeth 번호를 붙일지.
        front: 상악(세로 중심이 위쪽)→하악, 각 줄은 좌→우.   x: 좌→우.   y: 위→아래.
--teeth 정렬된 순서대로 붙일 FDI 번호. 치아 폴리곤 개수와 같아야 한다.
--frame 좌표 프레임(기본 1600x1200). overlay.png 크기와 같아야 한다.

점수 규칙은 Spring ScoreCalculator 와 같다: toothScore = max(0, 100 − 3 × areaRatio),
riskLevel 임계값 2/5/10/20 %, zoneScore = DETECTED 치아 toothScore 의 단순 평균.
areaRatio(%) = 병변 폴리곤 면적 / 치아 폴리곤 면적 × 100 (병변은 꼭짓점이 가장 많이 들어가는 치아에 귀속).
"""
import argparse
import json
import os
import shutil
import sys

DAMAGE_K = 3.0
SCORE_VERSION = "2.3"


def parse_args():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--zone", required=True, help="ViewType 이름 (예: OUTER_CENTER)")
    p.add_argument("--light", required=True, choices=["WHITE_LIGHT", "UV_LIGHT"])
    p.add_argument("--seg", required=True, help="YOLO 세그 txt 경로")
    p.add_argument("--teeth", required=True, help="정렬 순서대로 붙일 FDI 번호, 콤마 구분")
    p.add_argument("--sort", default="front", choices=["front", "x", "y"])
    p.add_argument("--frame", default="1600x1200", help="좌표 프레임 WxH")
    p.add_argument("--out-root", default=os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "src", "main", "resources", "demo-analysis"))
    p.add_argument("--confidence", default="0.75", help="치석 confidence(백색광). 콤마 구분으로 병변별 지정 가능")
    return p.parse_args()


def area(poly):
    n = len(poly)
    return abs(sum(poly[i][0] * poly[(i + 1) % n][1] - poly[(i + 1) % n][0] * poly[i][1] for i in range(n))) / 2


def centroid(poly):
    return sum(x for x, _ in poly) / len(poly), sum(y for _, y in poly) / len(poly)


def inside(pt, poly):
    x, y = pt
    n = len(poly)
    result = False
    for i in range(n):
        x1, y1 = poly[i]
        x2, y2 = poly[(i + 1) % n]
        if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
            result = not result
    return result


def risk(ratio):
    if ratio >= 20:
        return "CRITICAL"
    if ratio >= 10:
        return "HIGH"
    if ratio >= 5:
        return "MEDIUM"
    if ratio >= 2:
        return "LOW"
    return "VERY_LOW"


def score(ratio):
    return round(max(0.0, 100.0 - DAMAGE_K * ratio), 1)


def points(poly):
    return [{"x": x, "y": y} for x, y in poly]


def main():
    a = parse_args()
    w, h = (int(v) for v in a.frame.lower().split("x"))
    numbers = [int(t) for t in a.teeth.split(",") if t.strip()]

    teeth, lesions = [], []
    with open(a.seg, encoding="utf-8") as f:
        for line in f:
            t = line.split()
            if not t:
                continue
            cls = int(t[0])
            poly = [(round(float(t[i]) * w, 1), round(float(t[i + 1]) * h, 1)) for i in range(1, len(t) - 1, 2)]
            (teeth if cls == 0 else lesions).append(poly)

    if len(teeth) != len(numbers):
        sys.exit(f"치아 폴리곤 {len(teeth)}개인데 --teeth 는 {len(numbers)}개입니다.")

    if a.sort == "x":
        ordered = sorted(teeth, key=lambda p: centroid(p)[0])
    elif a.sort == "y":
        ordered = sorted(teeth, key=lambda p: centroid(p)[1])
    else:
        upper = sorted([p for p in teeth if centroid(p)[1] < h / 2], key=lambda p: centroid(p)[0])
        lower = sorted([p for p in teeth if centroid(p)[1] >= h / 2], key=lambda p: centroid(p)[0])
        ordered = upper + lower
    tooth_list = list(zip(numbers, ordered))

    assigned = []
    for lesion in lesions:
        best = max(
            ((sum(inside(v, p) for v in lesion), -abs(centroid(lesion)[0] - centroid(p)[0]), n) for n, p in tooth_list)
        )
        assigned.append((best[2], lesion))

    ratio = {n: 0.0 for n, _ in tooth_list}
    for n, lesion in assigned:
        ratio[n] += area(lesion)
    tooth_area = {n: area(p) for n, p in tooth_list}
    for n in ratio:
        ratio[n] = round(ratio[n] / tooth_area[n] * 100, 1)

    total_ratio = round(sum(area(l) for _, l in assigned) / sum(tooth_area.values()) * 100, 1) if assigned else 0.0
    zone_score = round(sum(score(ratio[n]) for n in ratio) / len(ratio), 1)
    uv = a.light == "UV_LIGHT"
    confidences = [float(c) for c in a.confidence.split(",")]

    tooth_area_json = [
        {"areaId": i + 1, "toothNumber": n, "polygon": points(p)} for i, (n, p) in enumerate(tooth_list)
    ]
    if uv:
        detected_issues = []
        tooth_statuses = []
        fluorescence = []
        for i, (n, p) in enumerate(tooth_list):
            regions = [l for tn, l in assigned if tn == n]
            fluorescence.append({
                "areaId": i + 1, "toothNumber": n, "surface": "OUTER", "status": "DETECTED",
                "plaqueRatio": ratio[n], "pixelCount": int(tooth_area[n]),
                "flaggedPixels": int(sum(area(l) for l in regions)), "skipped": False,
                "plaqueRegions": [
                    {"regionId": k + 1, "pixelCount": int(area(l)), "polygon": points(l)} for k, l in enumerate(regions)
                ],
                "calculusExcludedPixels": 0, "toothScore": score(ratio[n]), "riskLevel": risk(ratio[n]),
            })
        summary = {"totalPlaqueRatio": 0.0, "totalCalculusRatio": 0.0, "totalFluorescencePlaqueRatio": total_ratio}
        report_result = {
            "zoneScore": None, "zoneValid": False,
            "fluorescenceZoneScore": zone_score, "fluorescenceZoneValid": True,
        }
    else:
        detected_issues = [
            {"toothNumber": n, "issueType": "CALCULUS", "confidence": confidences[min(i, len(confidences) - 1)],
             "polygon": points(l)} for i, (n, l) in enumerate(assigned)
        ]
        tooth_statuses = [
            {"toothNumber": n, "surface": "OUTER", "status": "DETECTED", "lesionType": "CALCULUS",
             "areaRatio": ratio[n], "toothScore": score(ratio[n]), "riskLevel": risk(ratio[n])}
            for n, _ in tooth_list
        ]
        fluorescence = []
        summary = {"totalPlaqueRatio": 0.0, "totalCalculusRatio": total_ratio, "totalFluorescencePlaqueRatio": 0.0}
        report_result = {"zoneScore": zone_score, "zoneValid": True}

    report = {
        "code": "AI200",
        "message": f"구강 분석 완료 (시연용 고정 결과: {a.zone} / {a.light})",
        "success": True,
        "result": {
            "sessionId": None, "zone": a.zone, "surface": "OUTER",
            **report_result,
            "detectedToothCount": len(tooth_list), "expectedToothCount": len(tooth_list), "coverageRatio": 1.0,
            "scoreVersion": SCORE_VERSION, "summary": summary,
            "overlay": {"image": None, "width": w, "height": h, "format": "png"},
            "toothStatuses": tooth_statuses, "fluorescenceToothStatuses": fluorescence, "demoOutputDir": None,
        },
    }
    result = {"isSuccess": True, "message": "ok", "result": {
        "toothArea": tooth_area_json, "detectedIssues": detected_issues, "zoneScore": zone_score}}

    out = os.path.join(a.out_root, a.zone, a.light)
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "report.json"), "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=2)
    with open(os.path.join(out, "result.json"), "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=1)
    shutil.copyfile(a.seg, os.path.join(out, "segmentation.yolo.txt"))

    print(f"[{a.zone}/{a.light}] teeth={[n for n, _ in tooth_list]}")
    nonzero = {k: v for k, v in ratio.items() if v}
    print(f"  lesions={[(n, int(area(l))) for n, l in assigned]} ratios={nonzero}")
    print(f"  zoneScore={zone_score} totalRatio={total_ratio} -> {out}")


if __name__ == "__main__":
    main()
