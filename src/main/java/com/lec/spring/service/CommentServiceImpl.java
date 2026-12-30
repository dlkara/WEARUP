package com.lec.spring.service;

import com.lec.spring.domain.Comment;
import com.lec.spring.domain.QryCommentList;
import com.lec.spring.domain.QryResult;
import com.lec.spring.domain.User;
import com.lec.spring.repository.CommentRepository;
import com.lec.spring.security.MutationLog;
import com.lec.spring.security.ResourceAccess;
import org.apache.ibatis.session.SqlSession;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class CommentServiceImpl implements CommentService {
	
	private final CommentRepository commentRepository;
	private final ResourceAccess resourceAccess;
	
	public CommentServiceImpl(SqlSession sqlSession, ResourceAccess resourceAccess) {
		this.commentRepository = sqlSession.getMapper(CommentRepository.class);
		this.resourceAccess = resourceAccess;
		System.out.println("✅ CommentService() 생성");
	}
	
	
	// 특정 게시글의 댓글 가져오기
	@Override
	public QryCommentList list(Long postId) {
		QryCommentList list = new QryCommentList();
		
		List<Comment> comments = commentRepository.findByPost(postId);
		
		list.setCount(comments.size());
		list.setList(comments);
		list.setStatus("OK");
		
		return list;
	}
	
	// 댓글 작성
	@Override
	public QryResult write(Long postId, String content) {
		// - 작성자는 요청값이 아니라 로그인 정보에서 가져옴
		Long userId = resourceAccess.requireUserId();
		Comment comment = Comment.builder()
				.user(User.builder().id(userId).build())
				.content(content)
				.postId(postId)
				.build();
		
		
		int cnt = commentRepository.save(comment);
		MutationLog.success("CREATE", "COMMENT", comment.getId(), userId);
		
		QryResult result = QryResult.builder()
				.count(cnt)
				.status("OK")
				.build();
		
		return result;
	}
	
	// 댓글 삭제
	@Override
	public QryResult delete(Long id) {
		Comment stored = resourceAccess.requireCommentOwner(id);
		int cnt = commentRepository.deleteById(id);
		String status = "FAIL";
		
		if (cnt > 0) {
			status = "OK";
			MutationLog.success("DELETE", "COMMENT", id, stored.getUser().getId());
		}
		
		QryResult result = QryResult.builder()
				.count(cnt)
				.status(status)
				.build();
		
		return result;
	}
	
}
