package dev.aikitguides.redirectlab;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RedirectLocationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Environment environment;

    @Test
    void locationHeaderReflectsTomcatSetting() throws Exception {
        String caseId = System.getProperty("probe.case", "unknown");
        String expect = System.getProperty("probe.expect");
        if (expect == null) {
            throw new IllegalStateException("probe.expect is required");
        }

        String location = locationOf("/relative-redirect");
        String control = locationOf("/absolute-redirect");
        String form = location.startsWith("http://") || location.startsWith("https://") ? "absolute" : "relative";

        System.out.println("PROBE case=" + caseId
                + " boot=" + SpringBootVersion.getVersion()
                + " location=" + location
                + " form=" + form
                + " expect=" + expect
                + " oldKey=" + environment.getProperty("server.tomcat.use-relative-redirects")
                + " newKey=" + environment.getProperty("server.tomcat.servlet.use-relative-redirects"));
        System.out.println("PROBE control-location=" + control);

        assertEquals(expect, form, "unexpected Location form for case " + caseId);
        assertTrue(control.startsWith("https://public.example.org/"),
                "an application-supplied absolute URL must remain absolute");
    }

    private String locationOf(String path) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
        HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
        assertEquals(302, response.statusCode());
        return response.headers().firstValue("Location").orElse("<missing>");
    }
}
