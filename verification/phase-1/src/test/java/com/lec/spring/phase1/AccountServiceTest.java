package com.lec.spring.phase1;

import com.lec.spring.config.PrincipalBrandDetails;
import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.domain.*;
import com.lec.spring.repository.*;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.service.*;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccountServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final AuthorityRepository authorities = mock(AuthorityRepository.class);
    private final ItemRepository items = mock(ItemRepository.class);
    private final CommentRepository comments = mock(CommentRepository.class);
    private final RentalRepository rentals = mock(RentalRepository.class);
    private final BrandAttachmentRepository logos = mock(BrandAttachmentRepository.class);
    private final ResourceAccess access = new ResourceAccess(mock(PostRepository.class),
            mock(PostAttachmentRepository.class), items, comments, rentals, logos);
    private final UserServiceImpl service = new UserServiceImpl(new BCryptPasswordEncoder(4), users, authorities,
            mock(PlanRepository.class), mock(PaymentRepository.class), access, mock(com.lec.spring.service.NotificationService.class),
            mock(com.lec.spring.service.ReservationService.class), mock(org.springframework.transaction.PlatformTransactionManager.class));

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    private void login(Object principal) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "unused", List.of()));
    }
    private void user(long id) { login(new PrincipalUserDetails(User.builder().id(id).build())); }
    private void brand(long id) {
        login(new PrincipalBrandDetails(Brand.builder().id(id).build(), mock(BrandService.class)));
    }
    private void denied(Runnable operation, int status) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode().value()).isEqualTo(status));
    }

    @Test void signupFormCannotClaimSocialIdentity() {
        when(authorities.findByGrade("USER")).thenReturn(new Authority(1L, "USER"));
        User forged = User.builder().id(3L).username("mallory").password("pw")
                .provider("kakao").providerId("777").build();
        service.register(forged);
        verify(users).save(argThat(u -> u.getProvider() == null && u.getProviderId() == null));
    }

    @Test void brandSignupDoesNotTouchUserAuthority() {
        SqlSession session = mock(SqlSession.class);
        BrandRepository brands = mock(BrandRepository.class);
        when(session.getMapper(BrandRepository.class)).thenReturn(brands);
        when(authorities.findByGrade("BRAND")).thenReturn(new Authority(2L, "BRAND"));
        new BrandServiceImpl(new BCryptPasswordEncoder(4), authorities, session, items, mock(com.lec.spring.service.NotificationService.class),
                mock(com.lec.spring.service.ReservationService.class))
                .register(Brand.builder().id(7L).username("b").password("pw").build());
        verify(brands).save(any());
        verify(authorities, never()).addAuthority(any(), any());
    }

    @Test void socialMemberPasswordIsNeverChanged() {
        when(users.findById(5L)).thenReturn(User.builder().id(5L).provider("kakao").password("old").build());
        UserUpdateForm form = new UserUpdateForm();
        form.setName("새 이름");
        form.setPassword("injected");
        service.updateUserInfo(5L, form);
        verify(users).updateUserInfo(argThat(u -> u.getPassword().equals("old") && u.getName().equals("새 이름")));
    }

    @Test void ownershipChecksRejectOthersMissingRowsAndWrongAccountType() {
        when(comments.findById(10L)).thenReturn(Comment.builder().id(10L).user(User.builder().id(1L).build()).build());
        when(rentals.findById(20L)).thenReturn(Rental.builder().id(20L).item(Item.builder().id(30L).build()).build());
        when(items.findById(30L)).thenReturn(Item.builder().id(30L).brand(Brand.builder().id(1L).build()).build());
        BrandAttachment logo = new BrandAttachment();
        logo.setBrandId(1L);
        when(logos.findById(40L)).thenReturn(logo);

        // - 비로그인
        denied(() -> access.requireCommentOwner(10L), 403);
        denied(() -> access.requireRentalOwner(20L), 403);
        // - 번호가 같은 브랜드/회원으로 혼동되지 않는지 확인
        brand(1);
        denied(() -> access.requireCommentOwner(10L), 403);
        denied(access::requireUserId, 403);
        user(1);
        denied(() -> access.requireRentalOwner(20L), 403);
        denied(() -> access.requireBrandAttachmentOwner(40L), 403);
        denied(() -> access.requireOverdueCustomer(1L), 403);
        // - 다른 소유자
        user(2);
        denied(() -> access.requireCommentOwner(10L), 403);
        brand(2);
        denied(() -> access.requireRentalOwner(20L), 403);
        denied(() -> access.requireBrandAttachmentOwner(40L), 403);
        denied(() -> access.requireOverdueCustomer(1L), 403);
        // - 없는 자원
        denied(() -> access.requireRentalOwner(999L), 404);
        denied(() -> access.requireBrandAttachmentOwner(null), 404);
        // - 소유자
        brand(1);
        assertThat(access.requireRentalOwner(20L).getId()).isEqualTo(20L);
        assertThat(access.requireBrandAttachmentOwner(40L)).isSameAs(logo);
        user(1);
        assertThat(access.requireCommentOwner(10L).getId()).isEqualTo(10L);
    }
}
