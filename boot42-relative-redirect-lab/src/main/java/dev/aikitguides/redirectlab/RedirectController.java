package dev.aikitguides.redirectlab;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Hands Tomcat a context-relative path, exactly the case governed by
 * server.tomcat(.servlet).use-relative-redirects.
 */
@RestController
public class RedirectController {

    @GetMapping("/relative-redirect")
    public void relativeRedirect(HttpServletResponse response) throws IOException {
        response.sendRedirect("/target");
    }

    /** Control: the application supplies a full URL, Tomcat does not rewrite it. */
    @GetMapping("/absolute-redirect")
    public void absoluteRedirect(HttpServletResponse response) throws IOException {
        response.sendRedirect("https://public.example.org/target");
    }

    @GetMapping("/target")
    public String target() {
        return "ok";
    }
}
