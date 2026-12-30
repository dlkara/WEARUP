package com.lec.spring.phase6;

import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HealthTest extends Phase6Test {
    @Test void onlySimpleStatusIsPublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("\"UP\""), not(containsString("MySQL")), not(containsString("diskSpace")))));
        for (String path : new String[]{"/actuator", "/actuator/env", "/actuator/heapdump"}) {
            mvc.perform(get(path)).andExpect(status().is3xxRedirection());
            mvc.perform(get(path).session(login("alice"))).andExpect(status().is4xxClientError());
        }
    }
}
