package id.artivisi.tawqi.support;

import java.net.http.HttpClient;
import java.util.Map;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** HTTP client for the embedded server, addressing a virtual host. Never throws on error statuses. */
public final class Http {

    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();

    private Http() {
    }

    public static RestClient client(int port, String host) {
        return RestClient.builder()
                .requestFactory(new JdkClientHttpRequestFactory(HttpClient.newHttpClient()))
                .baseUrl("http://localhost:" + port)
                .defaultHeader(HttpHeaders.HOST, host)
                .defaultStatusHandler(status -> true, (req, res) -> { })
                .build();
    }

    /** multipart/form-data with a JSON {@code metadata} part and a PDF {@code file} part. */
    public static MultiValueMap<String, Object> multipart(Map<String, Object> metadata, byte[] pdf) {
        return multipart(metadata, pdf, "file");
    }

    /** multipart/form-data with a JSON {@code metadata} part and a PDF part named {@code filePart}. */
    public static MultiValueMap<String, Object> multipart(Map<String, Object> metadata, byte[] pdf, String filePart) {
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
        HttpHeaders pdfHeaders = new HttpHeaders();
        pdfHeaders.setContentType(MediaType.APPLICATION_PDF);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("metadata", new HttpEntity<>(JSON.writeValueAsString(metadata), jsonHeaders));
        body.add(filePart, new HttpEntity<>(new ByteArrayResource(pdf) {
            @Override
            public String getFilename() {
                return "document.pdf";
            }
        }, pdfHeaders));
        return body;
    }
}
