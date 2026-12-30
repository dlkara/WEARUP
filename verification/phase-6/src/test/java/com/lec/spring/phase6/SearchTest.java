package com.lec.spring.phase6;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.*;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SearchTest extends Phase6Test {
    private String page(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
    private List<Integer> ids(String kind, MockHttpServletRequestBuilder request) throws Exception {
        List<Integer> ids = new ArrayList<>();
        var matcher = Pattern.compile("/" + kind + "/detail/(\\d+)").matcher(page(request));
        while (matcher.find()) ids.add(Integer.valueOf(matcher.group(1)));
        return ids;
    }

    @Test void itemsMatchNameBrandAndCategory() throws Exception {
        assertThat(ids("item", get("/item/list").param("q", " 셔츠 "))).containsExactly(1);
        assertThat(ids("item", get("/item/list").param("q", "shirt"))).containsExactly(2);
        assertThat(ids("item", get("/item/list").param("q", "데일리"))).containsExactly(3, 2, 1);
        assertThat(ids("item", get("/item/category/{c}", "아우터").param("q", "데일리"))).containsExactly(3);
        assertThat(ids("item", get("/item/list").param("q", "  "))).hasSize(3);
        db.update("UPDATE Item SET is_exist=FALSE WHERE id=1");
        assertThat(ids("item", get("/item/list").param("q", "셔츠"))).isEmpty();
        assertThat(page(get("/item/list").param("q", "셔츠"))).contains("검색 결과가 없습니다");
    }

    @Test void specialCharactersAreSearchedAsIs() throws Exception {
        assertThat(ids("item", get("/item/list").param("q", "50%"))).containsExactly(3);
        assertThat(ids("item", get("/item/list").param("q", "%"))).containsExactly(3);
        assertThat(ids("item", get("/item/list").param("q", "_"))).isEmpty();
        assertThat(ids("item", get("/item/list").param("q", "' OR '1'='1"))).isEmpty();
        assertThat(page(get("/item/list").param("q", "\"><script>x</script>"))).doesNotContain("<script>x</script>");
        assertThat(ids("item", get("/item/list").param("q", "가".repeat(5000)))).isEmpty();
    }

    @Test void postsMatchTextButNotTags() throws Exception {
        db.update("INSERT INTO Post(id, user_id, content, items) VALUES (1,2,'<p>비 오는 <strong>날</strong> 코디</p>','트렌치'),(2,2,'산책','셔츠')");
        assertThat(ids("post", get("/post/list").param("q", "오는 날"))).containsExactly(1);
        assertThat(ids("post", get("/post/list").param("q", "셔츠"))).containsExactly(2);
        assertThat(ids("post", get("/post/list").param("q", "strong"))).isEmpty();
        assertThat(ids("post", get("/post/list"))).containsExactly(2, 1);
    }

    @Test void nextPageKeepsKeyword() throws Exception {
        for (int i = 10; i < 20; i++) db.update("INSERT INTO Item(id, brand_id, name, category, item_status) VALUES (?,1,'모자','잡화','A')", i);
        var link = Pattern.compile("data-next-page href=\"([^\"]+)\"").matcher(page(get("/item/list").param("q", "모자")));
        assertThat(link.find()).isTrue();
        assertThat(ids("item", get(java.net.URI.create(link.group(1).replace("&amp;", "&"))))).containsExactly(10);
    }
}
