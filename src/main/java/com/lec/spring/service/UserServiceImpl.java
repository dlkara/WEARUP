package com.lec.spring.service;

import com.lec.spring.domain.Authority;
import com.lec.spring.domain.Payment;
import com.lec.spring.domain.Plan;
import com.lec.spring.domain.User;
import com.lec.spring.domain.UserUpdateForm;
import com.lec.spring.repository.AuthorityRepository;
import com.lec.spring.repository.PaymentRepository;
import com.lec.spring.repository.PlanRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.security.EmailPolicy;
import com.lec.spring.security.MutationLog;
import com.lec.spring.security.ResourceAccess;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.session.SqlSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service 구현체 클래스
 * - 실제 서비스 로직을 수행하는 핵심 클래스
 * - SqlSession을 이용해 Repository(MyBatis Mapper) 주입
 * - 회원 정보 처리, 권한 연결, 비밀번호 암호화 등 업무 처리 담당
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    //비밀번호 암호화
    private final PasswordEncoder passwordEncoder;
    //DB에서 사용자, 권한 정보 조회
    private final UserRepository userRepository;
    private final AuthorityRepository authorityRepository;
    private final PlanRepository planRepository;
    private final PaymentRepository paymentRepository;
    private final ResourceAccess resourceAccess;
    private final NotificationService notificationService;
    private final ReservationService reservationService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public User findById(Long id) {
        return userRepository.findById(id);
    }

    /**
     * 사용자 아이디로 User 정보 조회 (로그인 시 사용됨)
     * → DB에서 사용자 검색 (대소문자 구분 막기 위해 대문자로 통일)
     */
    @Override
    public User findByUsername(String username) {
        return userRepository.findByUsername(username);
    }
    /**
     * 회원 가입 전 아이디 중복 확인
     * → 아이디가 존재하면 true, 없으면 false
     */
    @Override
    public boolean isExist(String username) {
        return findByUsername(username) != null;
    }

    /**
     * 회원가입 처리
     * 1) 아이디 대문자로 저장
     * 2) 비밀번호 암호화해서 저장
     * 3) DB에 저장 후
     * 4) 기본 권한(ROLE_USER) 부여
     */
    @Override
    public int register(User user){
        // - 가입 폼으로 소셜 계정 정보를 넣어 남의 소셜 로그인을 가로채지 못하게 제거
        user.setProvider(null);
        user.setProviderId(null);
        return insert(user);
    }

    @Override
    public User findBySocialAccount(String provider, String providerId) {
        return userRepository.findBySocialAccount(provider, providerId);
    }

    @Override
    @Transactional
    public User registerSocial(User user) {
        // - 누구도 모르는 회원별 난수. 일반 로그인은 PrincipalService에서도 차단
        user.setPassword(UUID.randomUUID().toString());
        insert(user);
        return userRepository.findById(user.getId());
    }

    private int insert(User user) {
        // 비밀번호 암호화
        user.setPassword(passwordEncoder.encode(user.getPassword()));

        // 기본 권한은 ROLE_USER
        Authority auth = authorityRepository.findByGrade("USER");
        if (auth != null) {
            user.setAuthId(auth.getId());  // 권한 ID 설정
        }
        user.setStatusPlan("INACTIVE");
        user.setStatusAccount("ACTIVE");
        user.setPoint(0);
        user.setRentalCnt(0);
        
        // DB에 사용자 저장
        int result = userRepository.save(user);

        if(user.getId() == null) {
            throw new RuntimeException("회원가입 실패: user.getId()가 null입니다.");
        }
        authorityRepository.addAuthority(user.getId(), auth.getId());
        return 1;
    }
    /**
     * 로그인한 사용자 ID로 권한 목록 조회
     * → Spring Security에서 로그인 시 getAuthorities() 호출용
     */
    @Override
    public List<Authority> selectAuthoritiesById(Long id) {
        User user = userRepository.findById(id); // 사용자 조회
        // 해당 사용자에 연결된 권한 목록 조회
        return authorityRepository.findByUser(user);
    }

    @Override
    public void updateUserInfo(Long userId, UserUpdateForm form) {
        User user = userRepository.findById(userId);
        user.setName(form.getName());
        user.setEmail(EmailPolicy.normalize(form.getEmail()));
        user.setPhoneNum(form.getPhoneNum());
        user.setZipcode(form.getZipcode());
        user.setAddress(form.getAddress());
        user.setAddressDetail(form.getAddressDetail());
        // - 소셜 회원의 비밀번호는 요청에 값이 있어도 바꾸지 않음
        if (!user.hasSocialLogin() && form.wantsPasswordChange()) {
            user.setPassword(passwordEncoder.encode(form.getPassword()));
        }
        userRepository.updateUserInfo(user);
        MutationLog.success("UPDATE", "USER", userId, userId);
    }

    @Override
    @Transactional
    public boolean subscribe(Long userId, Long planId) {
        Plan plan = planId == null ? null : planRepository.findByPlanId(planId);
        if (plan == null) throw new IllegalArgumentException("구독 등급을 선택해 주세요.");
        // - 결제 버튼을 두 번 눌러도 한 번만 결제되도록 구독 시작에 성공했을 때만 기록
        if (userRepository.startPlan(userId, planId) == 0) return false;

        paymentRepository.save(Payment.builder()
                .userId(userId)
                .planId(plan.getId())
                .price(plan.getPrice())
                .build());
        MutationLog.success("SUBSCRIBE", "USER", userId, userId);
        return true;
    }

    @Override
    public boolean hasActivePlan(Long userId) {
        return userRepository.hasActivePlan(userId);
    }

    @Override
    public void markAsDeleted(Long userId) {
        // - 회원 행을 먼저 잠가 대여 판정과 탈퇴가 동시에 일어나지 않게 함
        // - 대여 중이면 0행이라 탈퇴와 예약 취소를 하지 않고 거절
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            userRepository.lockById(userId);
            if (userRepository.updateStatusToDeleted(userId) == 0) {
                throw new RentalRejectedException("대여 중인 아이템이 있어 탈퇴할 수 없습니다.");
            }
        });
        // - 탈퇴한 회원의 대기를 먼저 닫아 두면, 그 사이 이 회원에게 새 차례가 나가지 않음
        reservationService.closeWaitingOfUser(userId);
        // - 탈퇴한 회원의 아직 끝나지 않은 예약 취소 (탈퇴가 커밋된 뒤)
        reservationService.cancelAllOfUser(userId);
    }

    @Override
    public void inactivateUser(Long userId) {
        Long brandId = resourceAccess.requireOverdueCustomer(userId);
        userRepository.updateStatusAccount(userId, "INACTIVE");
        MutationLog.success("SUSPEND", "USER", userId, brandId);
        // - 정지된 회원은 새 대여·예약이 안 되므로 남은 예약도 취소
        reservationService.cancelAllOfUser(userId);
        notificationService.notifyUser(userId, "연체로 계정이 정지되어 새로 대여할 수 없습니다. 상품을 반납한 뒤 관리자에게 문의해 주세요.", "/user/mypage/detail", null);
    }

    @Override
    public String findUserStatus(Long userId) {
        return userRepository.findStatusAccountById(userId);
    }

    @Override
    public void updateRentalCnt() {
        userRepository.resetRentalCnt();
    }

    @Override
    public void updatePlan() {
        userRepository.resetPlan();
    }

}
