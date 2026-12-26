package com.lec.spring.domain;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Comment {
	
	private Long id;
	
	@ToString.Exclude
	private User user;  // 댓글 작성자 (FK)
	
	@JsonIgnore // JSON 변환 시 제외하는 필드로 설정
	private Long postId;    // 게시글 id
	
	private String content; // 댓글 내용
	
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Seoul")
	@JsonProperty("regdate")
	private LocalDateTime regDate;
	
}
