package com.lec.spring.phase2;

import com.lec.spring.service.FileStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.*;

class FileStorageServiceTest {
    @TempDir Path temp;
    private final FileStorageService storage = new FileStorageService();

    static byte[] image(String format, int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, out)).isTrue();
        return out.toByteArray();
    }
    private static MockMultipartFile file(String name, String mime, byte[] bytes) {
        return new MockMultipartFile("f", name, mime, bytes);
    }

    @ParameterizedTest @ValueSource(strings = {"jpg", "png", "gif", "bmp"})
    void realImagesAreStoredUnderServerGeneratedName(String format) throws Exception {
        byte[] bytes = image(format, 1500, 900);
        // - 파일명과 MIME이 거짓이어도 실제 형식의 확장자로 저장
        var stored = storage.store(temp.resolve("up").toString(), file("../../../evil.html", "text/html", bytes));
        assertThat(stored.filename()).matches("[0-9a-f-]{36}\\." + format);
        assertThat(stored.sourcename()).isEqualTo("evil.html");
        assertThat(temp.resolve("up").resolve(stored.filename())).hasBinaryContent(bytes);
        try (var files = Files.walk(temp)) { assertThat(files.filter(f -> Files.isRegularFile(f) && !f.getParent().endsWith("thumb"))).hasSize(1); }
    }

    @Test void fakeBrokenAndOversizedImagesAreRejected() throws Exception {
        byte[] png = image("png", 200, 200);
        byte[] huge = image("png", 10, 10);
        ByteBuffer.wrap(huge).putInt(16, 60_000).putInt(20, 60_000);
        CRC32 crc = new CRC32();
        crc.update(huge, 12, 17);
        ByteBuffer.wrap(huge).putInt(29, (int) crc.getValue());
        for (byte[] bytes : new byte[][]{
                "<script>alert(1)</script>".getBytes(), "<svg xmlns='http://www.w3.org/2000/svg' onload='alert(1)'/>".getBytes(),
                "GIF89a<script>alert(1)</script>".getBytes(), Arrays.copyOf(png, 40), huge, image("tiff", 5, 5), new byte[0],
                "RIFF\0\0\0\177WEBPVP8 xxxxxxxx".getBytes(StandardCharsets.ISO_8859_1)}) {
            MockMultipartFile fake = file("photo.png", "image/png", bytes);
            assertThat(storage.isImage(fake)).isFalse();
            assertThatThrownBy(() -> storage.store(temp.toString(), fake)).isInstanceOf(ResponseStatusException.class);
        }
        assertThat(temp).isEmptyDirectory();
    }

    @Test void webpIsAcceptedByStructure() throws Exception {
        byte[] webp = java.util.Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");
        assertThat(storage.store(temp.toString(), file("a.webp", "image/webp", webp)).filename()).endsWith(".webp");
    }

    @Test void longNameFitsColumnAndDeleteStaysInsideDirectory() throws Exception {
        var stored = storage.store(temp.resolve("up").toString(), file("가".repeat(300) + ".png", "image/png", image("png", 3, 3)));
        assertThat(stored.sourcename()).hasSize(100).endsWith(".png");
        Path outside = Files.writeString(temp.resolve("keep.txt"), "keep");
        for (String name : new String[]{"../keep.txt", "", outside.toString()}) {
            assertThatThrownBy(() -> storage.delete(temp.resolve("up").toString(), name)).isInstanceOf(ResponseStatusException.class);
        }
        assertThat(outside).exists();
        storage.delete(temp.resolve("up").toString(), stored.filename());
        assertThat(temp.resolve("up")).isEmptyDirectory();
    }
}
