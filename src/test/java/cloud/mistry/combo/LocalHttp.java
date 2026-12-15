package cloud.mistry.combo;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** A plain GET to the app on 127.0.0.1, for tests that need a real port (the management server isn't reachable through MockMvc). */
final class LocalHttp
{
    /**
     * For {@code @SpringBootTest(properties = ...)}: tests only call 127.0.0.1, so bind both servers to it.
     * On a wildcard address, Tomcat on macOS can fail to wake its own acceptor when it stops, so each
     * server logs "Socket accept failed" and takes 2 s to close, enough to make PIT time out mutants.
     */
    static final String SERVER_ON_LOOPBACK = "server.address=127.0.0.1";

    static final String MANAGEMENT_ON_LOOPBACK = "management.server.address=127.0.0.1";

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private LocalHttp()
    {
    }

    /** @param headers Request headers as name/value pairs, for example "Accept-Encoding", "gzip". */
    static HttpResponse<String> get(int port, String path, String... headers) throws IOException, InterruptedException
    {
        return HTTP.send(request(port, path, headers), HttpResponse.BodyHandlers.ofString());
    }

    /** As {@link #get}, with the body as bytes: a gzipped body read as a String would be garbled. */
    static HttpResponse<byte[]> getBytes(int port, String path, String... headers) throws IOException, InterruptedException
    {
        return HTTP.send(request(port, path, headers), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static HttpRequest request(int port, String path, String... headers)
    {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        // HttpRequest.Builder.headers() rejects an empty list.
        if( headers.length > 0 ) request.headers(headers);
        return request.build();
    }
}
