# 시연용 고정 분석 결과 (demo-analysis)

`users.demo_mode = true` 인 계정의 촬영은 FastAPI 를 호출하지 않고 이 폴더의 고정 결과를 돌려준다.
(`DemoFixtureAiAnalysisClient`, 라우팅은 `RoutingAiAnalysisClient`)

## 폴더 구조

```
demo-analysis/
  <ViewType>/              # 촬영 구역: OUTER_CENTER, UPPER_FRONT, LOWER_LEFT_MOLAR …
    WHITE_LIGHT/
      report.json          # 필수. POST /api/ai/report/generate 응답
      result.json          # 필수. GET  /api/ai/task/{id}/result?include_geometry=true 응답
      overlay.png          # 선택. 결과 오버레이(report.json 의 overlay.image 가 비어 있을 때 사용)
    UV_LIGHT/
      report.json
      result.json
      fluorescence.json    # 선택. POST /api/ai/predict/plaque-fluorescence 응답(치석 2차 검증 정보)
      overlay.png
```

준비되지 않은 구역·광원을 촬영하면 그 이미지만 `AI5014`(AI_DEMO_FIXTURE_NOT_FOUND) 로 실패하고
세션의 나머지 구역은 계속 분석된다.

## 구역 추가 방법

1. 구강 모형을 해당 구역으로 촬영한 사진으로 FastAPI 파이프라인을 한 번 돌린다
   (task/init → preprocess → tooth-area → calculus(또는 plaque-fluorescence) → report/generate → result).
2. `report/generate` 응답을 `report.json`, `task/{id}/result?include_geometry=true` 응답을 `result.json` 으로 저장한다.
   Spring DTO 에 없는 필드가 섞여 있어도 무시되므로 응답 본문을 그대로 넣으면 된다.
3. 오버레이는 `report.json` 의 `overlay.image`(base64) 를 그대로 둬도 되고, 용량이 크면 `image` 를 비우고
   `overlay.png` 로 따로 둔다. `overlay.width/height` 는 반드시 남긴다(아래 좌표 변환에 쓴다).
4. 앱을 재시작하면 바로 반영된다.

## 폴리곤 좌표 변환

FastAPI 는 긴 변이 1600px 을 넘는 사진을 축소한 뒤 그 좌표계로 폴리곤을 낸다. 고정 결과를 만든 사진과
시연 중 업로드되는 사진의 해상도가 다를 수 있어서, `report.json` 의 `overlay.width/height` 를 고정 결과의
좌표 프레임으로 보고 업로드 사진의 FastAPI 프레임에 맞게 모든 `polygon` 의 x/y 를 비례 변환한다.
`overlay.width/height` 가 없으면 변환하지 않는다.

## 현재 준비된 구역

`source.jpg` 는 고정 결과를 만든 원본 촬영 사진(1600×1200)이다. 코드가 읽지는 않고, 시연 리허설 업로드용과
세그 파일 재생성용으로 둔다. 분석이 동작하려면 `report.json` + `result.json` 이 있어야 한다(O 표시).

| ViewType             | WHITE_LIGHT | UV_LIGHT | 비고 |
|----------------------|-------------|----------|------|
| OUTER_CENTER         | O           | O        | 치아 14개(13–23, 34–44). 백색광 치석 3곳(31, 41, 42), 구역 96.3점. UV 치태 없음, 100점 |
| UPPER_RIGHT_PREMOLAR | O           | O        | 설측 상악 우측 16·15·14·13. 백색광 치석 없음, 100점. UV 15번 치태 1곳, 구역 96.6점 |

## 세그 파일로 JSON 만들기 (FastAPI 응답이 없을 때)

지금 들어 있는 JSON 은 전부 세그멘테이션 모델 출력(`segmentation.yolo.txt`, YOLO seg 라벨 포맷:
`class x1 y1 x2 y2 …` 정규화 좌표, class 0 = 치아, 그 외 = 병변)을 `scripts/demo-analysis/generate_demo_fixture.py`
로 변환한 것이다. 치아 번호는 위치로 붙이고(`--sort` + `--teeth`), 병변은 꼭짓점이 가장 많이 들어가는 치아에 귀속한다.
areaRatio = 병변 폴리곤 면적 / 치아 폴리곤 면적(%), toothScore = 100 − 3 × areaRatio, riskLevel 은
`ScoreCalculator` 임계값(2/5/10/20%). 점수 산식이 바뀌면 스크립트도 같이 맞춰야 한다.

```
# 전치부(상악→하악, 각 줄 좌→우)
python scripts/demo-analysis/generate_demo_fixture.py --zone OUTER_CENTER --light UV_LIGHT \
    --seg teeth_seg.txt --sort front --teeth 23,22,21,11,12,13,34,33,32,31,41,42,43,44
# 설측 구역(위→아래)
python scripts/demo-analysis/generate_demo_fixture.py --zone UPPER_RIGHT_PREMOLAR --light UV_LIGHT \
    --seg tooth15_plaque_seg.txt --sort y --teeth 16,15,14,13
```

실행하면 해당 폴더에 `report.json`, `result.json`, `segmentation.yolo.txt` 가 생긴다. `overlay.png` 는 따로 넣는다.
