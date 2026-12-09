package dev.pppp.service.game;

import java.nio.file.Files;
import java.nio.file.Path;

/** Trainer class pictures from a ROM: DumpPics <rom> <dir> name=hexClass... writes <dir>/<name>.png (PlayerPic is package private). */
public class DumpPics {
    public static void main(String[] args) throws Exception {
        byte[] rom = Files.readAllBytes(Path.of(args[0]));
        for (int i = 2; i < args.length; i++) {
            String[] w = args[i].split("=");
            byte[] png = PlayerPic.png(rom, Integer.parseInt(w[1], 16));
            if (png != null) Files.write(Path.of(args[1], w[0] + ".png"), png);
            else System.out.println("no picture for " + w[0]);
        }
    }
}
