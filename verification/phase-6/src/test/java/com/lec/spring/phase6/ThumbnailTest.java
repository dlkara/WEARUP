package com.lec.spring.phase6;

import com.lec.spring.service.FileStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ThumbnailTest extends Phase6Test {
    @Autowired FileStorageService storage;
    private final String directory = UPLOAD.resolve("item").toString();

    // - 왼쪽 절반은 빨강, 오른쪽 절반은 파랑. 용량이 줄어드는지 보기 위해 잡음 추가
    private static byte[] image(String format, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        java.util.Random random = new java.util.Random(1);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int noise = random.nextInt(40);
            image.setRGB(x, y, x < width / 2 ? new Color(215 + noise, noise, noise).getRGB() : new Color(noise, noise, 215 + noise).getRGB());
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
    private static byte[] withOrientation(byte[] jpeg, int orientation) {
        byte[] exif = {(byte) 0xFF, (byte) 0xE1, 0, 34, 'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1,
                1, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0, 0, 0, 0, 0};
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(jpeg, 0, 2);
        output.writeBytes(exif);
        output.write(jpeg, 2, jpeg.length - 2);
        return output.toByteArray();
    }
    private String store(byte[] bytes) throws IOException {
        return storage.store(directory, new MockMultipartFile("f", "f", null, bytes)).filename();
    }
    private BufferedImage served(String name) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(mvc.perform(get("/upload/item/thumb/" + name)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=2592000"))).andReturn().getResponse().getContentAsByteArray()));
    }

    @Test void largeImagesAreShrunkAndDeletedTogether() throws Exception {
        for (String format : new String[]{"png", "jpg"}) {
            byte[] original = image(format, 2000, 1000);
            String name = store(original);
            Path thumbnail = Path.of(directory, "thumb", name);
            assertThat(Files.size(thumbnail)).isLessThan(original.length / 2);
            BufferedImage small = served(name);
            assertThat(new int[]{small.getWidth(), small.getHeight()}).containsExactly(640, 320);
            assertThat(Files.readAllBytes(Path.of(directory, name))).isEqualTo(original);
            storage.delete(directory, name);
            assertThat(thumbnail).doesNotExist();
            mvc.perform(get("/upload/item/thumb/" + name)).andExpect(status().isNotFound());
        }
    }

    @Test void phonePhotosKeepTheirDirection() throws Exception {
        // - 6: 시계 방향으로 90도 돌려야 바로 보이는 사진. 왼쪽 빨강이 위로 와야 함
        BufferedImage small = served(store(withOrientation(image("jpg", 1600, 800), 6)));
        assertThat(new int[]{small.getWidth(), small.getHeight()}).containsExactly(320, 640);
        Color top = new Color(small.getRGB(160, 100)), bottom = new Color(small.getRGB(160, 540));
        assertThat(top.getRed()).isGreaterThan(top.getBlue() + 100);
        assertThat(bottom.getBlue()).isGreaterThan(bottom.getRed() + 100);
        // - 8: 반대 방향. 왼쪽 빨강이 아래로 와야 함
        small = served(store(withOrientation(image("jpg", 1600, 800), 8)));
        top = new Color(small.getRGB(160, 100));
        assertThat(top.getBlue()).isGreaterThan(top.getRed() + 100);
    }

    @Test void smallImagesUseTheOriginal() throws Exception {
        String name = store(image("png", 300, 200));
        assertThat(Path.of(directory, "thumb", name)).doesNotExist();
        assertThat(served(name).getWidth()).isEqualTo(300);
        mvc.perform(get("/upload/item/thumb/../../secret.txt")).andExpect(status().is4xxClientError());
        db.update("INSERT INTO ItemAttachment(item_id, sourcename, filename) VALUES (1,'a',?)", name);
        mvc.perform(get("/item/list")).andExpect(content().string(containsString("/upload/item/thumb/" + name)));
    }
}
