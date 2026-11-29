package dev.pppp.controller;

import dev.pppp.exception.NotFoundException;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.game.Printouts;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The player's own Game Boy Printer printouts (Printouts); ?download=1 saves it as a file. */
@RestController
public class PrintoutController {
    private final Printouts printouts;

    public PrintoutController(Printouts printouts) {
        this.printouts = printouts;
    }

    @GetMapping("/api/v1/me/prints/{id}.png")
    public ResponseEntity<FileSystemResource> print(@PathVariable String id, @RequestParam(defaultValue = "false") boolean download,
                                                    Authentication auth) {
        Path file = printouts.find(CurrentUser.id(auth), id);
        if (file == null) throw new NotFoundException("No such printout");
        var res = ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate());
        if (download) {
            res.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("ppppv2-print-" + id + ".png").build().toString());
        }
        return res.body(new FileSystemResource(file));
    }
}
