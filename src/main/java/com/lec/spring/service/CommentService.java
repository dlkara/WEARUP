package com.lec.spring.service;

import com.lec.spring.domain.QryCommentList;
import com.lec.spring.domain.QryResult;

public interface CommentService {
	
	// 특정 글(postId) 의 댓글 목록
	QryCommentList list(Long postId);
	
	// 특정 글(postId) 에 로그인한 회원이 댓글 작성
	QryResult write(Long postId, String content);
	
	// 본인이 작성한 댓글(id) 삭제
	QryResult delete(Long id);
	
}
