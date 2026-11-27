package id.artivisi.tawqi.support;

import id.artivisi.tawqi.TawqiTestConfig;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads what Tawqi delivered to the Mailpit container. */
public final class Mailbox {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Mail(String subject, String text) {
    }

    private Mailbox() {
    }

    /** Messages addressed to {@code address}, oldest first. */
    public static List<Mail> to(String address) {
        JsonNode list = get("/search?query=" + URLEncoder.encode("to:\"" + address + "\"", StandardCharsets.UTF_8));
        List<Mail> mails = new ArrayList<>();
        for (JsonNode m : list.get("messages")) {
            JsonNode full = get("/message/" + m.get("ID").asString());
            mails.add(new Mail(full.get("Subject").asString(), full.get("Text").asString()));
        }
        return mails.reversed();
    }

    private static JsonNode get(String path) {
        try {
            HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(TawqiTestConfig.mailpitApi() + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                throw new IllegalStateException("Mailpit " + path + ": HTTP " + r.statusCode());
            }
            return JSON.readTree(r.body());
        } catch (IOException e) {
            throw new IllegalStateException("Mailpit " + path, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }
}
