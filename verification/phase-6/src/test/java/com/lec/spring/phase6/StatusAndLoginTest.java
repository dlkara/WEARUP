package com.lec.spring.phase6;

import com.lec.spring.scheduler.RentalScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class StatusAndLoginTest extends Phase6Test {
    @Autowired RentalScheduler rentalScheduler;

    @Test void overdueIsMarkedWithoutOpeningTheList() {
        db.update("INSERT INTO Rental(id, user_id, item_id, return_due_at, status, returned_at) VALUES "
                + "(1,2,1,NOW()-INTERVAL 1 DAY,'RENTED',NULL),(2,2,2,NOW()+INTERVAL 1 DAY,'RENTED',NULL),(3,2,3,NOW()-INTERVAL 1 DAY,'RETURNED',NOW())");
        rentalScheduler.markOverdue();
        assertThat(db.queryForList("SELECT status FROM Rental ORDER BY id", String.class)).containsExactly("OVERDUE", "RENTED", "RETURNED");
    }

    @Test void accountStatusIsShownOnlyWithCorrectPassword() throws Exception {
        db.update("UPDATE User SET status_account='DELETED' WHERE id=2");
        db.update("UPDATE User SET provider='kakao', provider_id='7' WHERE id=3");
        String unknown = loginUrl("nobody", "pw");
        assertThat(unknown).contains("아이디나 비밀번호가 틀렸습니다");
        for (String username : new String[]{"alice", "bob", "brand2"}) assertThat(loginUrl(username, "wrong")).isEqualTo(unknown);
        assertThat(loginUrl("alice", "pw")).contains("탈퇴한 계정입니다");
        assertThat(loginUrl("brand2", "pw")).contains("승인을 기다리는");
        assertThat(loginUrl("bob", "pw")).isEqualTo(unknown);
        assertThat(loginUrl("brand1", "pw")).doesNotContain("error");
    }

    @Test void suspensionNoticeIsVisible() throws Exception {
        db.update("INSERT INTO Rental(id, user_id, item_id, return_due_at, status) VALUES (1,2,1,NOW()-INTERVAL 1 DAY,'OVERDUE')");
        MockHttpSession brand = login("brand1");
        var flash = mvc.perform(post("/brand/rental/deactivate/2").with(csrf()).session(brand)).andExpect(redirectedUrl("/brand/rental/list")).andReturn().getFlashMap();
        mvc.perform(get("/brand/rental/list").session(brand).flashAttrs(flash)).andExpect(content().string(containsString("계정이 정지되었습니다")));
    }
}
