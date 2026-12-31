package com.lec.spring.phase6;

import com.lec.spring.scheduler.RentalScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class NotificationTest extends Phase6Test {
    @Autowired RentalScheduler rentalScheduler;

    private List<String> messages(String recipient, int id) {
        return db.queryForList("SELECT message FROM Notification WHERE " + recipient + "=? ORDER BY id", String.class, id);
    }
    private void send(MockHttpSession session, String path, Object... args) throws Exception {
        mvc.perform(post(path, args).with(csrf()).session(session)).andExpect(status().is(lessThan(400)));
    }

    @Test void orderAndDeliveryNotifyEachSideOnce() throws Exception {
        MockHttpSession alice = login("alice"), brand = login("brand1");
        mvc.perform(post("/order/complete/1").with(csrf()).session(alice).param("phoneNum", "010-1234-5678").param("zipcode", "1").param("address", "서울").param("addressDetail", "1"));
        assertThat(messages("brand_id", 1)).singleElement().asString().contains("옥스퍼드 셔츠", "주문");
        int rental = num("SELECT id FROM Rental");
        for (int i = 0; i < 2; i++) mvc.perform(post("/brand/delivery/complete").with(csrf()).session(brand).param("rentalId", "" + rental)).andExpect(status().isOk());
        assertThat(messages("user_id", 2)).singleElement().asString().contains("배송이 완료");
        assertThat(messages("user_id", 3)).isEmpty();
    }

    @Test void listShowsOnlyMineAndMarksRead() throws Exception {
        db.update("INSERT INTO Notification(user_id, brand_id, message, link) VALUES (2,NULL,'앨리스<b>알림</b>','/item/list'),(NULL,2,'브랜드2 알림','/brand/list'),(3,NULL,'밥 알림','/item/list')");
        MockHttpSession alice = login("alice");
        mvc.perform(get("/item/list").session(alice)).andExpect(content().string(containsString("notification-count\">1<")));
        mvc.perform(get("/notifications").session(alice)).andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("앨리스&lt;b&gt;알림"), containsString("unread"), not(containsString("브랜드2 알림")), not(containsString("밥 알림")))));
        mvc.perform(get("/item/list").session(alice)).andExpect(content().string(not(containsString("notification-count"))));
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE read_at IS NULL")).isEqualTo(2);
        mvc.perform(get("/notifications").session(login("brand1"))).andExpect(content().string(containsString("받은 알림이 없습니다")));
        mvc.perform(get("/notifications")).andExpect(redirectedUrl("/login"));
    }

    @Test void returnRemindersAreSentOnce() {
        db.update("INSERT INTO Rental(id, user_id, item_id, return_due_at, status, returned_at) VALUES "
                + "(1,2,1,NOW()+INTERVAL 5 HOUR,'RENTED',NULL),(2,2,2,NOW()+INTERVAL 3 DAY,'RENTED',NULL),(3,3,3,NOW()-INTERVAL 1 HOUR,'RENTED',NULL),(4,3,1,NOW()+INTERVAL 1 HOUR,'RETURNED',NOW())");
        rentalScheduler.markOverdue();
        rentalScheduler.markOverdue();
        assertThat(messages("user_id", 2)).singleElement().asString().contains("옥스퍼드 셔츠 반납 예정일이");
        assertThat(messages("user_id", 3)).singleElement().asString().contains("50% 울 코트 반납이 늦어지고");
    }

    @Test void adminActionsNotify() throws Exception {
        MockHttpSession admin = login("admin");
        send(admin, "/admin/brands/2/approve");
        assertThat(messages("brand_id", 2)).singleElement().asString().contains("승인");
        db.update("INSERT INTO RefundRequest(id, user_id, amount) VALUES (1,2,10000),(2,2,20000)");
        send(admin, "/admin/refunds/1/complete");
        send(admin, "/admin/refunds/2/reject");
        db.update("INSERT INTO Rental(id, user_id, item_id, return_due_at, status) VALUES (1,2,1,NOW()-INTERVAL 1 DAY,'OVERDUE')");
        send(login("brand1"), "/brand/rental/deactivate/2");
        send(admin, "/admin/users/2/release");
        assertThat(messages("user_id", 2)).satisfiesExactly(m -> assertThat(m).contains("10,000원 환급이 처리"), m -> assertThat(m).contains("20,000원 환급이 반려"),
                m -> assertThat(m).contains("정지되어"), m -> assertThat(m).contains("해제"));
    }

    @Test void oldNotificationsAreDeleted() {
        db.update("INSERT INTO Notification(user_id, message, link, created_at) VALUES (2,'a','/',NOW()-INTERVAL 91 DAY),(2,'b','/',NOW())");
        rentalScheduler.deleteOldNotifications();
        assertThat(messages("user_id", 2)).containsExactly("b");
    }
}
