package com.habitooth.backend.domain.user.repository;

import com.habitooth.backend.domain.user.entity.UserMissingTooth;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserMissingToothRepository extends JpaRepository<UserMissingTooth, Long> {
    List<UserMissingTooth> findAllByUserId(Long userId);

    /**
     * 사용자의 결손치 행을 벌크 삭제한다. 덮어쓰기 재삽입 전에 즉시 실행돼
     * {@code (user_id, tooth_number)} 유니크 충돌을 방지한다.
     *
     * <p>파생 메서드(엔티티 로드 후 {@code em.remove})로 두면 DELETE 가 flush 까지 미뤄지는 반면,
     * IDENTITY 전략의 {@code save()} 는 INSERT 를 즉시 실행하므로 같은 치아 번호를 다시 저장할 때
     * INSERT 가 DELETE 보다 먼저 나가 {@code uq_user_tooth} 에 걸렸다 (HabitLogRepository 와 같은 문제).
     */
    @Modifying
    @Query("DELETE FROM UserMissingTooth t WHERE t.userId = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
