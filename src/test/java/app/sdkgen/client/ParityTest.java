package app.sdkgen.client;

import app.sdkgen.client.Authenticator.OAuth2Authenticator;
import app.sdkgen.client.Credentials.HttpBearer;
import app.sdkgen.client.Credentials.OAuth2;
import app.sdkgen.client.Exception.Authenticator.InvalidAccessTokenException;
import app.sdkgen.client.TokenStore.MemoryTokenStore;
import com.sun.net.httpserver.HttpServer;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.net.URIBuilder;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The behaviour which is tested here is identical in all SDKgen client libraries
 */
public class ParityTest {
    private HttpServer server;
    private final List<String> requests = new ArrayList<>();

    @After
    public void tearDown() {
        if (this.server != null) {
            this.server.stop(0);
        }
    }

    /**
     * Answers with the given bodies and records all requests, the last body is repeated
     */
    private String start(int status, String... bodies) throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            this.requests.add(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization") + " " + exchange.getRequestHeaders().get("Accept"));
            byte[] out = bodies[Math.min(this.requests.size(), bodies.length) - 1].getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        this.server.start();

        return "http://127.0.0.1:" + this.server.getAddress().getPort();
    }

    private OAuth2 credentials(String url) {
        return new OAuth2("id", "secret", url + "/token", url + "/auth?tenant=1", new MemoryTokenStore(), List.of("a", "b"));
    }

    private void get(CloseableHttpClient client, String url) throws IOException {
        client.execute(new HttpGet(url), response -> EntityUtils.toString(response.getEntity()));
    }

    @Test
    public void testQuery() {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("float", 13.0);
        parameters.put("list", List.of("a", "b"));
        parameters.put("empty", "");
        parameters.put("missing", null);

        URIBuilder builder = new URIBuilder();
        new Parser("https://api.acme.com", new com.fasterxml.jackson.databind.ObjectMapper()).query(builder, parameters);

        List<String> result = new ArrayList<>();
        builder.getQueryParams().forEach(pair -> result.add(pair.getName() + "=" + pair.getValue()));

        Assert.assertEquals(List.of("float=13", "list=a,b", "empty="), result);
    }

    @Test
    public void testRedirectUrlUsesConfiguredScopes() throws Exception {
        String url = new OAuth2Authenticator(this.credentials("https://api.acme.com")).buildRedirectUrl("", null, null);

        Assert.assertTrue(url, url.contains("tenant=1&"));
        Assert.assertTrue(url, url.matches(".*scope=a(\\+|%20)b.*"));
        Assert.assertEquals(url, url.indexOf('?'), url.lastIndexOf('?'));
    }

    @Test
    public void testTokenWithoutLifetimeIsReused() throws Exception {
        String url = this.start(200, "{\"access_token\":\"first\"}");
        CloseableHttpClient client = new HttpClientFactory(new OAuth2Authenticator(this.credentials(url))).factory();

        this.get(client, url + "/a");
        this.get(client, url + "/b");

        Assert.assertEquals(1, this.requests.stream().filter(request -> request.startsWith("/token")).count());
    }

    @Test
    public void testTokenWhichExpiresSoonIsReplaced() throws Exception {
        String url = this.start(200, "{\"access_token\":\"first\",\"expires_in\":60}", "{}", "{\"access_token\":\"second\",\"expires_in\":3600}", "{}");
        CloseableHttpClient client = new HttpClientFactory(new OAuth2Authenticator(this.credentials(url))).factory();

        this.get(client, url + "/a");
        this.get(client, url + "/b");

        Assert.assertTrue(this.requests.toString(), this.requests.get(3).startsWith("/b Bearer second"));
    }

    @Test
    public void testTokenError() throws Exception {
        String url = this.start(500, "<html>");

        Assert.assertThrows(InvalidAccessTokenException.class, () -> new OAuth2Authenticator(this.credentials(url)).fetchAccessTokenByClientCredentials());
    }

    @Test
    public void testAcceptHeader() throws Exception {
        String url = this.start(200, "{}");
        CloseableHttpClient client = new HttpClientFactory(AuthenticatorFactory.factory(new HttpBearer("token"))).factory();

        HttpGet request = new HttpGet(url);
        request.addHeader("Accept", "text/plain");
        client.execute(request, response -> EntityUtils.toString(response.getEntity()));
        this.get(client, url);

        Assert.assertTrue(this.requests.get(0), this.requests.get(0).endsWith("[text/plain]"));
        Assert.assertTrue(this.requests.get(1), this.requests.get(1).endsWith("[application/json]"));
    }
}
