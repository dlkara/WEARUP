package com.lec.spring.controller;

import com.lec.spring.service.RentalRejectedException;
import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.domain.*;
import com.lec.spring.repository.PlanRepository;
import com.lec.spring.service.BookingRules;
import com.lec.spring.service.ItemAttachmentService;
import com.lec.spring.service.ItemService;
import com.lec.spring.service.RentalService;
import com.lec.spring.service.ReservationService;
import com.lec.spring.service.UserService;
import com.lec.spring.util.KoreaTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.List;

@Controller
@RequestMapping("/order")
public class OrderController {

	private final ItemService itemService;
	private final OrderValidator orderValidator;
	private final RentalService rentalService;
	private final ItemAttachmentService itemAttachmentService;
	private final UserService userService;
	private final PlanRepository planRepository;
	private final ReservationService reservationService;

	public OrderController(
			ItemService itemService,
			OrderValidator orderValidator,
			RentalService rentalService,
			ItemAttachmentService itemAttachmentService,
			UserService userService,
			PlanRepository planRepository,
			ReservationService reservationService
	) {
		this.itemService = itemService;
		this.orderValidator = orderValidator;
		this.rentalService = rentalService;
		this.itemAttachmentService = itemAttachmentService;
		this.userService = userService;
		this.planRepository = planRepository;
		this.reservationService = reservationService;
	}

	@GetMapping("/detail/{id}")
	public String orderDetail(
			@PathVariable("id") Long id,
			@RequestParam(value = "startDate", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
			@AuthenticationPrincipal PrincipalUserDetails principal,
			Model model,
			RedirectAttributes redirectAttributes
	) {
		// - 시작일을 주지 않으면 오늘 대여. 지난 날짜와 구독 기간 밖의 날짜는 고를 수 없음
		LocalDate today = KoreaTime.today();
		if (startDate != null && !isSelectable(startDate, today)) {
			redirectAttributes.addFlashAttribute("rentalError", invalidDateMessage(startDate, today));
			return "redirect:/item/detail/" + id;
		}
		LocalDate start = startDate == null ? today : startDate;

		// 상품 및 대표 이미지
		Item item = itemService.detail(id);
		List<ItemAttachment> attachments = itemAttachmentService.findByItemId(id);
		ItemAttachment attachment = !attachments.isEmpty() ? attachments.get(0) : null;
		model.addAttribute("item", item);
		model.addAttribute("attachment", attachment);
		
		// 로그인 사용자 정보
		User nowUser = userService.findById(principal.getUser().getId());
		model.addAttribute("user", nowUser);
		
		addBookingModel(model, nowUser, start);
		model.addAttribute("startDate", start);
		model.addAttribute("startParam", startDate);
		return "order/detail";
	}

	// - 고를 수 있는 시작일: 오늘부터 구독 마지막 날(27일 뒤)까지. 너무 먼 날짜는 날짜 계산 자체가 실패하므로 먼저 거름
	private static boolean isSelectable(LocalDate start, LocalDate today) {
		return !start.isBefore(today) && !start.isAfter(today.plusDays(BookingRules.SUBSCRIPTION_LAST_OFFSET));
	}

	private static String invalidDateMessage(LocalDate start, LocalDate today) {
		return start.isBefore(today) ? "지난 날짜는 선택할 수 없습니다." : "선택할 수 없는 날짜입니다.";
	}

	// 시작일, 반납 예정일, 그 주의 남은 횟수를 화면에 넘김
	// - 이번 주 사용 횟수는 예약 기준으로 셈 (rental_cnt는 스케줄러 주기에 따라 늦을 수 있음)
	private void addBookingModel(Model model, User user, LocalDate start) {
		int rentalCnt = reservationService.usedCount(user.getId(), start);
		Plan plan = planRepository.findByPlanId(user.getPlanId());
		int totalCnt = plan != null ? plan.getCount() : 0;
		int remainCnt = Math.max(totalCnt - rentalCnt, 0);

		model.addAttribute("totalCnt", totalCnt);
		model.addAttribute("remainCnt", remainCnt);
		model.addAttribute("startDate", start);
		model.addAttribute("dueDate", start.plusDays(Reservation.RENTAL_DAYS));
		model.addAttribute("isBooking", start.isAfter(KoreaTime.today()));
	}


	@GetMapping("/complete/{id}")
	public String orderComplete(@PathVariable Long id,
			@RequestParam(value = "startDate", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
			Model model) {
		Item item = itemService.detail(id);
		model.addAttribute("item", item);
		// - 미래 날짜면 예약 완료 안내와 기간을 보여 줌
		if (startDate != null && startDate.isAfter(KoreaTime.today())) {
			model.addAttribute("booked", true);
			model.addAttribute("startDate", startDate);
			model.addAttribute("dueDate", startDate.plusDays(Reservation.RENTAL_DAYS));
		}
		return "order/complete";
	}

	@PostMapping("/complete/{id}")
	public String completeOrder(
			@PathVariable Long id,
			@RequestParam(value = "startDate", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
			@ModelAttribute("user") User user,
			BindingResult result,
			@AuthenticationPrincipal PrincipalUserDetails principal,
			Model model,
			RedirectAttributes redirectAttributes
	) {
		// - 시작일을 주지 않으면 오늘 대여. 돌아가는 주소에도 시작일을 그대로 붙임
		String back = "/order/detail/" + id + (startDate == null ? "" : "?startDate=" + startDate);
		LocalDate today = KoreaTime.today();
		LocalDate start = startDate == null ? today : startDate;

		// 사용자 정보 가져오기
		User loginUser = userService.findById(principal.getUser().getId());

		// 계정 상태 검사
		if (!"ACTIVE".equals(loginUser.getStatusAccount())) {
			redirectAttributes.addFlashAttribute("inactiveError", "계정 비활성화 상태입니다.");
			return "redirect:" + back;
		}
		
		// 플랜 구독 여부 검사
		Long planId = loginUser.getPlanId();
		if (planId == null) {
			redirectAttributes.addFlashAttribute("planNullError", "요금제를 구독해 주세요.");
			return "redirect:" + back;
		}

		// - 날짜가 맞지 않으면 날짜를 고르는 화면이 아니라 상품 상세로 돌려보냄
		if (!isSelectable(start, today)) {
			redirectAttributes.addFlashAttribute("rentalError", invalidDateMessage(start, today));
			return "redirect:/item/detail/" + id;
		}
		
		// 대여 가능 횟수 검사 (시작일이 속한 주 기준)
		int rentalCnt = reservationService.usedCount(loginUser.getId(), start);
		Plan plan = planRepository.findByPlanId(planId);
		int totalCnt = plan != null ? plan.getCount() : 0;
		if (rentalCnt >= totalCnt) {
			redirectAttributes.addFlashAttribute("rentalCntError", "대여 가능 횟수는 모두 소진했습니다.");
			return "redirect:" + back;
		}

		orderValidator.validate(user, result);
		if (result.hasErrors()) {
			if (result.hasFieldErrors("phoneNum")) {
				model.addAttribute("error_phoneNum",
						result.getFieldError("phoneNum").getDefaultMessage());
			}
			if (result.hasFieldErrors("address")) {
				model.addAttribute("error_address",
						result.getFieldError("address").getDefaultMessage());
			}
			if (result.hasFieldErrors("addressDetail")) {
				model.addAttribute("error_addressDetail",
						result.getFieldError("addressDetail").getDefaultMessage());
			}
		
			// 다시 상품 정보 세팅
			Item item = itemService.detail(id);
			model.addAttribute("item", item);

			List<ItemAttachment> attachments = itemAttachmentService.findByItemId(item.getId());
			ItemAttachment attachment = attachments.isEmpty() ? null : attachments.get(0);
			model.addAttribute("attachment", attachment);
			addBookingModel(model, loginUser, start);
			model.addAttribute("startParam", startDate);

			return "order/detail";
		}

		try {
			// - 오늘이면 바로 대여, 이후 날짜면 예약
			if (start.isEqual(today)) {
				rentalService.rentItem(loginUser.getId(), id, user);
			} else {
				reservationService.reserve(loginUser.getId(), id, start, user);
			}
		} catch (RentalRejectedException e) {
			redirectAttributes.addFlashAttribute("rentalError", e.getMessage());
			return "redirect:" + back;
		}

		return start.isEqual(today)
				? "redirect:/order/complete/" + id
				: "redirect:/order/complete/" + id + "?startDate=" + start;
	}

}
