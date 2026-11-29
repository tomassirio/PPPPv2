package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** A printout is the paper's rows of 160 pixels, written 3x as a PNG. */
class PrinterTest {
    @Test
    void paperBecomesAThreeTimesPng() throws Exception {
        int[] paper = new int[160 * 10];
        Arrays.fill(paper, 0xFFFFFF);
        paper[160 * 2 + 5] = 0x000000; // row 2, column 5
        Path png = Files.createTempDirectory("print").resolve("p.png");
        Printouts.write(paper, png);
        var img = ImageIO.read(png.toFile());
        assertThat(img.getWidth()).isEqualTo(480);
        assertThat(img.getHeight()).isEqualTo(30);
        assertThat(img.getRGB(5 * 3 + 1, 2 * 3 + 2) & 0xFFFFFF).isZero();
        assertThat(img.getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xFFFFFF);
    }
}
