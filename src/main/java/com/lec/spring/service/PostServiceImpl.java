package com.lec.spring.service;

import com.lec.spring.domain.Comment;
import com.lec.spring.domain.PostAttachment;
import com.lec.spring.domain.Post;
import com.lec.spring.domain.User;
import com.lec.spring.repository.CommentRepository;
import com.lec.spring.repository.PostAttachmentRepository;
import com.lec.spring.repository.PostRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.util.HtmlSanitizer;
import com.lec.spring.util.U;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.security.MutationLog;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.session.SqlSession;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class PostServiceImpl implements PostService {
	
	@Value("${app.upload.path.post}")
	private String uploadDir;
	
	private final PostRepository postRepository;
	private final UserRepository userRepository;
	private final PostAttachmentRepository postAttachmentRepository;
	private final PostAttachmentService postAttachmentService;
	private final CommentRepository commentRepository;
	private final ResourceAccess resourceAccess;
	private final FileStorageService fileStorageService;
	
	public PostServiceImpl(SqlSession sqlSession, PostAttachmentRepository postAttachmentRepository,
	                       PostAttachmentService postAttachmentService, CommentRepository commentRepository, ResourceAccess resourceAccess,
	                       FileStorageService fileStorageService) {
		this.postRepository = sqlSession.getMapper(PostRepository.class);
		this.userRepository = sqlSession.getMapper(UserRepository.class);
		this.postAttachmentRepository = sqlSession.getMapper(PostAttachmentRepository.class);
		this.postAttachmentService = postAttachmentService;
		this.commentRepository = commentRepository;
		this.resourceAccess = resourceAccess;
		this.fileStorageService = fileStorageService;
	}
	
	
	// 전체 게시글 목록 가져오기
	@Override
	public List<Post> list() {
		List<Post> posts = postRepository.findAll();
		
		for (Post post : posts) {
			// postId 에 연결된 이미지 파일 전부 조회
			List<PostAttachment> attachments = postAttachmentRepository.findByPostId(post.getId());
			
			if (attachments != null && !attachments.isEmpty()) {
				// id 기준 오름차순으로 정렬
				PostAttachment representative = attachments.stream()
						.min(Comparator.comparing(PostAttachment::getPostId))
						.orElse(null);
				
				// id가 가장 작은 파일만 남기기
				post.setFileList(Collections.singletonList(representative));
			}
			
			// postId 에 연결된 댓글 전부 조회
			List<Comment> comments = commentRepository.findByPost(post.getId());
			post.setCommentList(comments);
			
			// 본문 HTML 태그 제거 후 표시
			String plain = Jsoup.parse(post.getContent()).text();
			post.setContent(plain);
		}
		
		return posts;
	}
	
	// 게시글 작성
	@Override
	public int write(Post post, Map<String, MultipartFile> files) {
		// 현재 로그인한 작성자 정보
		User user = U.getLoggedUser();
		
		// 위 정보는 session 의 정보이고, 디시 DB 에서 읽어온다.
		user = userRepository.findById(user.getId());
		post.setUser(user);  // 글 작성자 세팅.
		
		post.setContent(HtmlSanitizer.clean(post.getContent()));
		int cnt = postRepository.save(post);   // 글 먼저 저장 -> AI 된 PK값(id) 받아오기 가능
		// ✅ 글 작성 완료 후 포인트 500 지급
		userRepository.addPoint(user.getId(), 500);
		
		// 첨부파일 추가
		addFiles(files, post.getId());
		MutationLog.success("CREATE", "POST", post.getId(), user.getId());
		return cnt;
	}
	
	// 특정 글(id)에 첨부파일(들)(files) 추가
	private void addFiles(Map<String, MultipartFile> files, Long id) {
		if (files == null) return;
		
		for (Map.Entry<String, MultipartFile> e : files.entrySet()) {
			// name="upfile##" 인 경우만 첨부파일 등록
			//  -> 다른 웹에디터와 섞이지 않도록 하기 위함 (ex: summernote)
			if (!e.getKey().startsWith("upfile")) continue;
			// 물리적인 파일 저장
			PostAttachment file = upload(e.getValue());
			
			// 저장 성공 시, DB 에 파일 저장
			if (file != null) {
				file.setPostId(id);    // FK 설정 (게시물 id)
				postAttachmentRepository.save(file);    // INSERT
			}
		}
	}
	
	// 이미지 확인과 저장은 FileStorageService 에서 처리
	private PostAttachment upload(MultipartFile multipartFile) {
		// 담긴 파일이 없으면 pass
		if (multipartFile.isEmpty()) return null;
		
		try {
			FileStorageService.StoredFile stored = fileStorageService.store(uploadDir, multipartFile);
			return PostAttachment.builder()
					.filename(stored.filename()) // 저장된 파일명
					.sourcename(stored.sourcename()) // 원본 파일명
					.build();
		} catch (IOException e) {
			log.error("event=POST_FILE_WRITE_FAILED reasonCode=STORAGE_WRITE_FAILED exceptionType={}", e.getClass().getSimpleName());
			throw new RuntimeException(e);
		}
	}
	
	// 특정 게시글 상세 조회
	@Override
	public Post detail(Long id) {
		Post post = postRepository.findById(id);
		
		if (post != null) {
			// - 정화하기 전에 저장된 글도 안전하게 표시
			post.setContent(HtmlSanitizer.clean(post.getContent()));
			
			// 첨부파일(들) 정보 가져오기
			List<PostAttachment> fileList = postAttachmentRepository.findByPostId(post.getId());
			
			// User 정보 가져오기
			if (post.getUser() == null) {
				User user = postRepository.findUserById(post.getId());
				post.setUser(user);
			}
			
			// Post 에 첨부파일 세팅
			post.setFileList(fileList); // 템플릿 엔진에서 받아서 view 생성
		}
		
		return post;
	}
	
	// 특정 게시글 수정하기
	@Override
	public int update(Post post, Map<String, MultipartFile> files, Long[] delfile) {
		// - 컨트롤러를 거치지 않아도 변경 전에 작성자와 첨부 소속 확인
		Post stored = resourceAccess.requirePostOwner(post.getId());
		List<PostAttachment> deletions = resourceAccess.requirePostAttachments(post.getId(), delfile);
		post.setContent(HtmlSanitizer.clean(post.getContent()));
		int result = postRepository.update(post);
		addFiles(files, post.getId());
		for (PostAttachment file : deletions) {
			delFile(file);
			postAttachmentRepository.delete(file);
		}
		if (result > 0) MutationLog.success("UPDATE", "POST", post.getId(), stored.getUser().getId());

		return result;
	}
	
	// 특정 첨부파일을 물리적으로 삭제
	private void delFile(PostAttachment file) {
		try {
			fileStorageService.delete(uploadDir, file.getFilename());
		} catch (ResponseStatusException ex) {
			log.error("event=POST_FILE_DELETE_FAILED resourceId={} reasonCode={}", file.getId(), ex.getReason());
		}
	}
	
	@Override
	@Transactional
	public int deleteById(Long id) {
		// - 첨부파일을 지우기 전에 DB 작성자부터 확인
		Post stored = resourceAccess.requirePostOwner(id);
		// 연결된 첨부파일 모두 삭제
		postAttachmentService.deleteByPostId(id);
		// 게시글 레코드 삭제
		int result = postRepository.delete(stored);
		if (result > 0) MutationLog.success("DELETE", "POST", id, stored.getUser().getId());
		return result;
	}

	@Override
	public List<Post> findByUserId(Long userId) {
		List<Post> posts =  postRepository.findByUserId(userId);
		
		for (Post post : posts) {
			// 1. 특정 게시물의 모든 첨부파일 조회
			List<PostAttachment> attachments = postAttachmentRepository.findByPostId(post.getId());
			
			if (attachments != null && !attachments.isEmpty()) {
				// 2. id 가 가장 작은 대표 이미지 선정
				PostAttachment representative = attachments.stream()
						.min(Comparator.comparing(PostAttachment::getId))
						.orElse(attachments.get(0));
				
				// fileList 에 세팅
				post.setFileList(Collections.singletonList(representative));
			}
		}
		
		return posts;
	}
}
