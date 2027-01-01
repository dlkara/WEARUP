package com.lec.spring.controller;

import com.lec.spring.service.RefundService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.domain.*;
import com.lec.spring.repository.PlanRepository;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.service.PaymentService;
import com.lec.spring.service.PostService;
import com.lec.spring.service.RentalRejectedException;
import com.lec.spring.service.RentalService;
import com.lec.spring.service.ReservationService;
import com.lec.spring.service.UserService;
import com.lec.spring.service.WaitlistService;
import com.lec.spring.util.KoreaTime;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.lec.spring.domain.UserUpdateValidator;

import java.time.LocalDateTime;
import java.util.List;
import java.time.LocalDateTime;

@Controller
@RequestMapping("/user")
public class UserController {
	
	private final PlanRepository planRepository;
	private final PaymentService paymentService;
	private final RentalService rentalService;
	private final PostService postService;
	private final UserService userService;
	private final UserUpdateValidator userUpdateValidator;
	private final ResourceAccess resourceAccess;
	private final PasswordEncoder passwordEncoder;
	private final RefundService refundService;
	private final ReservationService reservationService;
	private final WaitlistService waitlistService;
	
	public UserController(
			PlanRepository planRepository,
			PaymentService paymentService,
			RentalService rentalService,
			PostService postService,
			UserService userService,
			UserUpdateValidator userUpdateValidator,
			ResourceAccess resourceAccess,
			PasswordEncoder passwordEncoder,
			RefundService refundService,
			ReservationService reservationService,
			WaitlistService waitlistService
	) {
		this.planRepository = planRepository;
		this.paymentService = paymentService;
		this.rentalService = rentalService;
		this.postService = postService;
		this.userService = userService;
		this.userUpdateValidator = userUpdateValidator;
		this.resourceAccess = resourceAccess;
		this.passwordEncoder = passwordEncoder;
		this.refundService = refundService;
		this.reservationService = reservationService;
		this.waitlistService = waitlistService;
	}
	
	@GetMapping("/mypage/detail")
	public void showMyPage(
			@AuthenticationPrincipal PrincipalUserDetails principalUserDetails, // 로그인한 사용자 정보 가져오기
			Model model //뷰에 데이터 넘기기 위함
	) {
		//로그인한 사용자의 인증 정보 기반으로 ID 추출
		Long id = principalUserDetails.getUser().getId();
		User user = userService.findById(id); //해당 ID로 DB에서 사용자 전체 정보를 조회,
		if (user.getPlanId() != null) {
			//유저의 planid를 기준으로 플랜 정보를 조회해
			Plan plan = planRepository.findByPlanId(user.getPlanId());
			user.setPlan(plan); //유저 객체에 Plan 객체를 주입하여
		} else {
			user.setPlan(new Plan()); // NPE 방지
		}
		
		Plan plan = user.getPlan();
		int totalCnt = plan.getCount() == null ? 0 : plan.getCount();
		
		// Payment 정보 가져오기
		Payment payment = paymentService.findLatestByUserId(user.getId());
		// 💡 payment가 null일 수도 있으니 확인 후 model에 추가
		if (payment != null) {
			model.addAttribute("paidAt", payment.getPaidAt());
			
			// ✅ 구독 만료일 계산 (28일 후)
			LocalDateTime expiredAt = payment.getPaidAt().plusDays(28);
			payment.setExpiredAt(expiredAt);
			model.addAttribute("expiredAt", payment.getExpiredAt());
		} else {
			model.addAttribute("paidAt", null);
			model.addAttribute("expiredAt", null);
		}
		
		// 대여 내역
		List<Rental> rentals = rentalService.findAllByUserId(id);
		model.addAttribute("rentals", rentals);
		
		// 대여할 때마다 -1씩 카운트
		model.addAttribute("totalCnt", totalCnt);
		// - 이번 주 사용 횟수는 예약 기준으로 셈 (rental_cnt는 스케줄러 주기에 따라 늦을 수 있음)
		int usedCnt = reservationService.usedCount(id, KoreaTime.today());
		int remainingCnt = Math.max(totalCnt - usedCnt, 0);
		
		model.addAttribute("usedCnt", usedCnt);
		model.addAttribute("remainingCnt", remainingCnt);
		
		List<Post> myPosts = postService.findByUserId(user.getId());
		model.addAttribute("myPosts", myPosts);
		
		model.addAttribute("user", user);
	}
	
	// 내 예약 목록 (회원 전용. 브랜드 계정이면 403)
	@GetMapping("/reservations")
	public String myReservations(Model model) {
		Long userId = resourceAccess.requireUserId();
		model.addAttribute("reservations", reservationService.findMine(userId));
		model.addAttribute("waitlist", waitlistService.findMine(userId));
		model.addAttribute("today", KoreaTime.today());
		return "user/reservations";
	}

	// 예약 취소. 시작 전인 본인 예약만 (서비스에서 판정)
	@PostMapping("/reservations/{id}/cancel")
	public String cancelReservation(@PathVariable Long id, RedirectAttributes redirectAttributes) {
		try {
			reservationService.cancel(id);
			redirectAttributes.addFlashAttribute("msg", "예약을 취소했습니다.");
		} catch (RentalRejectedException e) {
			redirectAttributes.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/user/reservations";
	}

	@PostMapping("/withdraw")
	public String withdraw(@AuthenticationPrincipal PrincipalUserDetails principal, RedirectAttributes redirectAttributes,
	                       HttpServletRequest request, HttpServletResponse response) {
		Long userId = principal.getUser().getId();
		int activeRentalCount = rentalService.countActiveRentalsByUserId(userId);
		if (activeRentalCount > 0) {
			redirectAttributes.addFlashAttribute("error", "대여 중인 아이템이 있어 탈퇴할 수 없습니다.");
			return "redirect:/user/mypage/detail";  // 또는 적절한 마이페이지/에러 페이지로
		}

		try {
			userService.markAsDeleted(userId);  // status_account = 'DELETED'
		} catch (RentalRejectedException e) {
			// - 조회 뒤에 대여가 생긴 경우. 위와 같은 안내만 하고 로그아웃하지 않음
			redirectAttributes.addFlashAttribute("error", "대여 중인 아이템이 있어 탈퇴할 수 없습니다.");
			return "redirect:/user/mypage/detail";
		}
		new SecurityContextLogoutHandler().logout(request, response, null);
		return "redirect:/login?logout";
	}
	
	
	@GetMapping("/mypage/update")
	public void updateForm(Model model) {
		User stored = userService.findById(resourceAccess.requireUserId());
		model.addAttribute("user", UserUpdateForm.from(stored));
		model.addAttribute("socialAccount", stored.hasSocialLogin());
	}
	
	@PostMapping("/mypage/update")
	public String updateSubmit(@ModelAttribute("user") UserUpdateForm form,
	                           BindingResult result,
	                           Model model) {
		// - 수정 대상은 요청값이 아니라 로그인한 회원으로 고정
		User stored = userService.findById(resourceAccess.requireUserId());
		userUpdateValidator.validate(form, result);
		if (!stored.hasSocialLogin()) {
			boolean matches = form.getCurrentPassword() != null
					&& passwordEncoder.matches(form.getCurrentPassword(), stored.getPassword());
			userUpdateValidator.validatePassword(form, stored.getEmail(), matches, result);
		}
		if (result.hasErrors()) {
			form.setUsername(stored.getUsername());
			model.addAttribute("socialAccount", stored.hasSocialLogin());
			return "user/mypage/update";
		}
		
		userService.updateUserInfo(stored.getId(), form);
		return "redirect:/user/mypage/detail";
	}
	
	
	@GetMapping("/payment")
	public String paymentForm(@AuthenticationPrincipal PrincipalUserDetails principalUserDetails,
	                          RedirectAttributes redirectAttrs) {
		if (userService.hasActivePlan(principalUserDetails.getUser().getId())) {
			redirectAttrs.addFlashAttribute("error", "구독 만료 후에만 변경 가능합니다.");
			return "redirect:/user/mypage/detail";
		}
		return "user/payment";
	}
	
	@PostMapping("/payment")
	public String submitPayment(
			@AuthenticationPrincipal PrincipalUserDetails principalUserDetails,
			@RequestParam(required = false) Long planId,
			HttpServletRequest request,
			RedirectAttributes redirectAttrs
	) {
		Long id = principalUserDetails.getUser().getId();
		
		try {
			if (!userService.subscribe(id, planId)) {
				redirectAttrs.addFlashAttribute("error", "구독 만료 후에만 변경 가능합니다.");
			}
		} catch (IllegalArgumentException e) {
			redirectAttrs.addFlashAttribute("error", e.getMessage());
			return "redirect:/user/payment";
		}
		
		return "redirect:/user/mypage/detail";
	}
	
	
	@GetMapping("/mypage/point")
	public void pointRefundForm(
			@AuthenticationPrincipal PrincipalUserDetails principalUserDetails,
			Model model
	) {
		User user = userService.findById(principalUserDetails.getUser().getId());
		model.addAttribute("user", user);
		model.addAttribute("refundForm", new RefundForm());
		model.addAttribute("refunds", refundService.findByUserId(user.getId()));
	}
	
	@PostMapping("/mypage/point")
	public String refundPoint(
			@AuthenticationPrincipal PrincipalUserDetails principalUserDetails,
			@Valid @ModelAttribute("refundForm") RefundForm refundForm,
			BindingResult bindingResult,
			RedirectAttributes redirectAttributes,
			Model model
	) {
		User user = userService.findById(principalUserDetails.getUser().getId());
		model.addAttribute("user", user);
		
		if (bindingResult.hasErrors()) {
			model.addAttribute("refunds", refundService.findByUserId(user.getId()));
			return "user/mypage/point";
		}
		
		try {
			refundService.request(user.getId(), refundForm);
			redirectAttributes.addFlashAttribute("success", "환급을 신청했습니다. 데모 서비스이므로 실제로 지급되지 않습니다.");
		} catch (IllegalArgumentException e) {
			redirectAttributes.addFlashAttribute("error", e.getMessage());
		}
		
		return "redirect:/user/mypage/point";
		
	}
	
}
