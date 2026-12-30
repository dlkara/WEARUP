package com.lec.spring.repository;

import com.lec.spring.domain.Comment;
import org.apache.ibatis.annotations.Param;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

public interface CommentRepository {
	
	// 특정 글(post_id) 의 댓글 목록
	List<Comment> findByPost(Long postId);
	
	// 댓글 작성 <-- Comment
	int save(Comment comment);
	
	// 댓글 단건 조회 (작성자 확인용)
	Comment findById(Long id);
	
	// 특정 댓글 (id) 삭제
	int deleteById(Long id);

}
