package com.habitooth.backend.domain.mypage.service;

import com.habitooth.backend.domain.device.repository.UserDeviceRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.domain.user.entity.User;
import com.habitooth.backend.domain.user.entity.UserMissingTooth;
import com.habitooth.backend.domain.user.repository.UserMissingToothRepository;
import com.habitooth.backend.domain.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("MypageService.replaceToothProfile - 결손치 덮어쓰기")
class MypageServiceTest {

    private static final long USER_ID = 4L;

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserDeviceRepository userDeviceRepository;
    @Mock
    private ScanSessionRepository scanSessionRepository;
    @Mock
    private UserMissingToothRepository userMissingToothRepository;

    @Test
    @DisplayName("기존 행 벌크 삭제가 재삽입보다 먼저 호출된다 (같은 치아를 다시 저장해도 유니크 충돌 없음)")
    void deletesBeforeInsertingSameTooth() {
        User user = User.builder().build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        MypageService service = new MypageService(
                userRepository, userDeviceRepository, scanSessionRepository, userMissingToothRepository);

        service.replaceToothProfile(USER_ID, List.of(18, 28));

        InOrder inOrder = inOrder(userMissingToothRepository);
        inOrder.verify(userMissingToothRepository).deleteAllByUserId(USER_ID);
        inOrder.verify(userMissingToothRepository, times(2)).save(any(UserMissingTooth.class));

        ArgumentCaptor<UserMissingTooth> captor = ArgumentCaptor.forClass(UserMissingTooth.class);
        verify(userMissingToothRepository, times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(UserMissingTooth::getUserId, UserMissingTooth::getToothNumber)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(USER_ID, 18),
                        org.assertj.core.groups.Tuple.tuple(USER_ID, 28));
        assertThat(user.isToothProfileSet()).isTrue();
    }

    @Test
    @DisplayName("중복 번호는 한 번만 저장하고, 빈 배열이면 삭제만 하고 저장하지 않는다")
    void dedupesAndHandlesEmpty() {
        User user = User.builder().build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        MypageService service = new MypageService(
                userRepository, userDeviceRepository, scanSessionRepository, userMissingToothRepository);

        service.replaceToothProfile(USER_ID, List.of(18, 18, 18));
        verify(userMissingToothRepository, times(1)).save(any(UserMissingTooth.class));

        service.replaceToothProfile(USER_ID, List.of());
        verify(userMissingToothRepository, times(2)).deleteAllByUserId(USER_ID);
        verify(userMissingToothRepository, times(1)).save(any(UserMissingTooth.class));
        verify(userMissingToothRepository, never()).saveAll(any());
    }
}
