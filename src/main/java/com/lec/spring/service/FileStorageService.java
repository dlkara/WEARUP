package com.lec.spring.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * - 게시글·상품·브랜드 이미지를 저장하고 지우는 유일한 경로
 * - 요청의 파일명과 MIME은 믿지 않고 실제 내용으로 형식을 판단
 * - 저장명은 서버가 만든 UUID와 판단한 형식의 확장자로만 구성
 */
@Slf4j
@Service
public class FileStorageService {
    // - 목록용 작은 이미지를 원본과 같은 이름으로 저장하는 하위 폴더
    public static final String THUMBNAIL_DIRECTORY = "thumb";
    public static final String REJECT_MESSAGE = "JPG, PNG, GIF, BMP, WEBP 이미지만 업로드할 수 있습니다.";

    private static final Map<String, String> EXTENSIONS = Map.of(
            "jpeg", ".jpg", "png", ".png", "gif", ".gif", "bmp", ".bmp");
    // - 파일은 작지만 펼치면 매우 커지는 이미지 차단
    private static final long MAX_PIXELS = 50_000_000L;
    private static final int DECODE_SIZE = 512;
    // - DB의 sourcename 길이
    private static final int MAX_SOURCE_NAME = 100;

    public record StoredFile(String filename, String sourcename) { }

    public boolean isImage(MultipartFile file) {
        try {
            return detectExtension(file.getBytes()) != null;
        } catch (IOException ex) {
            log.warn("event=FILE_INSPECTION_FAILED reasonCode=READ_FAILED exceptionType={}", ex.getClass().getSimpleName());
            return false;
        }
    }

    // - 컨트롤러에서 확인하지 않았더라도 이미지가 아니면 여기서 거부
    public StoredFile store(String directory, MultipartFile file) throws IOException {
        byte[] bytes = file.getBytes();
        String extension = detectExtension(bytes);
        if (extension == null) {
            log.warn("event=FILE_REJECTED reasonCode=IMAGE_UNSUPPORTED sizeBytes={}", bytes.length);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "IMAGE_UNSUPPORTED");
        }
        String filename = UUID.randomUUID() + extension;
        Path root = root(directory);
        Files.createDirectories(root);
        Files.write(root.resolve(filename), bytes);
        storeThumbnail(root, filename, bytes);
        return new StoredFile(filename, displayName(file.getOriginalFilename()));
    }

    // - 실패해도 목록에서 원본을 대신 보여주므로 업로드는 계속 진행
    private static void storeThumbnail(Path root, String filename, byte[] bytes) {
        try {
            byte[] thumbnail = Thumbnail.create(bytes);
            if (thumbnail == null) return;
            Path folder = root.resolve(THUMBNAIL_DIRECTORY);
            Files.createDirectories(folder);
            Files.write(folder.resolve(filename), thumbnail);
        } catch (IOException | RuntimeException ex) {
            log.warn("event=THUMBNAIL_FAILED exceptionType={}", ex.getClass().getSimpleName());
        }
    }

    public void delete(String directory, String filename) {
        Path root = root(directory);
        Path target = root.resolve(filename).normalize();
        if (!target.startsWith(root) || target.equals(root)) {
            log.error("event=FILE_DELETE_FAILED reasonCode=STORAGE_PATH_INVALID");
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_PATH_INVALID");
        }
        try {
            Files.deleteIfExists(root.resolve(THUMBNAIL_DIRECTORY).resolve(root.relativize(target)));
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            log.error("event=FILE_DELETE_FAILED reasonCode=CLEANUP_FAILED exceptionType={}", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "CLEANUP_FAILED");
        }
    }

    private static Path root(String directory) {
        return Path.of(directory).toAbsolutePath().normalize();
    }

    // - 화면 표시용 이름. 경로와 제어 문자를 빼고 길이 제한
    private static String displayName(String original) {
        String name = original == null ? "" : original.substring(
                Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).replaceAll("\\p{Cntrl}", "").trim();
        if (name.isEmpty()) return "image";
        return name.length() > MAX_SOURCE_NAME ? name.substring(name.length() - MAX_SOURCE_NAME) : name;
    }

    // - 허용한 이미지면 확장자, 아니면 null 반환
    private static String detectExtension(byte[] bytes) {
        if (isWebp(bytes)) return ".webp";
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                String extension = EXTENSIONS.get(reader.getFormatName().toLowerCase(Locale.ROOT));
                if (extension == null) return null;
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > MAX_PIXELS) return null;
                // - 실제로 펼쳐지는지 확인하되 축소해서 읽어 메모리 사용 제한
                ImageReadParam param = reader.getDefaultReadParam();
                int step = Math.max(1, Math.max(width, height) / DECODE_SIZE);
                param.setSourceSubsampling(step, step, 0, 0);
                return reader.read(0, param) == null ? null : extension;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ex) {
            // - 손상된 이미지는 디코더에 따라 여러 종류의 예외 발생
            return null;
        }
    }

    // - JDK에 WEBP 디코더가 없어 파일 구조만 확인
    private static boolean isWebp(byte[] bytes) {
        if (bytes.length < 20 || !ascii(bytes, 0, 4).equals("RIFF") || !ascii(bytes, 8, 4).equals("WEBP")) return false;
        String chunk = ascii(bytes, 12, 4);
        long size = (bytes[4] & 0xFFL) | (bytes[5] & 0xFFL) << 8 | (bytes[6] & 0xFFL) << 16 | (bytes[7] & 0xFFL) << 24;
        return size + 8 <= bytes.length && (chunk.equals("VP8 ") || chunk.equals("VP8L") || chunk.equals("VP8X"));
    }

    private static String ascii(byte[] bytes, int offset, int length) {
        return new String(bytes, offset, length, StandardCharsets.US_ASCII);
    }
}
