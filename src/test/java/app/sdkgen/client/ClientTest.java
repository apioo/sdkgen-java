package app.sdkgen.client;

import app.sdkgen.client.Authenticator.OAuth2Authenticator;
import app.sdkgen.client.Credentials.Anonymous;
import app.sdkgen.client.Credentials.ApiKey;
import app.sdkgen.client.Credentials.HttpBearer;
import app.sdkgen.client.Credentials.OAuth2;
import app.sdkgen.client.Exception.Authenticator.InvalidAccessTokenException;
import app.sdkgen.client.Exception.ClientException;
import app.sdkgen.client.TokenStore.FileTokenStore;
import app.sdkgen.client.TokenStore.MemoryTokenStore;
import app.sdkgen.client.generated.Client;
import app.sdkgen.client.generated.TestRequest;
import com.sun.net.httpserver.HttpServer;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Tests the client against a local server which records the received requests
 */
public class ClientTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private HttpServer server;
    private String baseUrl;
    private int status;
    private String response;
    private final List<String> requests = new ArrayList<>();

    @Before
    public void setUp() throws IOException {
        this.status = 200;
        this.response = "{}";
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            this.requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("Authorization") + " " + body);
            byte[] out = this.response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(this.status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        this.server.start();
        this.baseUrl = "http://127.0.0.1:" + this.server.getAddress().getPort();
    }

    @After
    public void tearDown() {
        this.server.stop(0);
    }

    @Test
    public void testBodyEncoding() throws ClientException {
        TestRequest payload = new TestRequest();
        payload.setString("\u20ac");
        payload.setDateString(LocalDate.of(2024, 9, 22));
        payload.setDateTimeString(OffsetDateTime.parse("2024-09-22T10:09:00+02:00"));

        new Client(this.baseUrl, new HttpBearer("my_token")).product().create(payload);

        Assert.assertEquals("POST /anything Bearer my_token {\"string\":\"\u20ac\",\"dateString\":\"2024-09-22\",\"dateTimeString\":\"2024-09-22T10:09:00+02:00\"}", this.requests.get(0));
    }

    @Test
    public void testTextEncoding() throws ClientException {
        new Client(this.baseUrl, new Anonymous()).product().text("\u20ac");
        new Client(this.baseUrl, new Anonymous()).product().form(List.of(new BasicNameValuePair("a", "\u20ac")));

        Assert.assertEquals("POST /anything/text null \u20ac", this.requests.get(0));
        Assert.assertEquals("POST /anything/form null a=%E2%82%AC", this.requests.get(1));
    }

    @Test
    public void testApiKeyInQuery() throws ClientException {
        new Client(this.baseUrl, new ApiKey("se cret", "key", "query")).product().getAll(1, null, null);

        Assert.assertTrue(this.requests.get(0), this.requests.get(0).startsWith("GET /anything?startIndex=1&key=se%20cret null"));
    }

    @Test
    public void testAccessToken() throws Exception {
        FileTokenStore store = new FileTokenStore(this.folder.getRoot().getPath(), null);
        Client client = new Client(this.baseUrl, this.newCredentials(store));

        this.response = "{\"access_token\":\"first\",\"refresh_token\":\"refresh\",\"expires_in\":60,\"id_token\":\"foo\"}";
        client.product().getAll(null, null, null);

        Assert.assertTrue(this.requests.get(0), this.requests.get(0).endsWith("grant_type=client_credentials&scope=a+b"));
        Assert.assertEquals("first", store.get().getAccessToken());
        Assert.assertTrue(store.get().getExpiresInTimestamp() <= (System.currentTimeMillis() / 1000) + 60);

        // the token expires soon so it gets refreshed
        this.requests.clear();
        this.response = "{\"access_token\":\"second\",\"expires_in\":3600}";
        client.product().getAll(null, null, null);

        Assert.assertTrue(this.requests.get(0), this.requests.get(0).contains("Basic aWQ6c2VjcmV0 grant_type=refresh_token&refresh_token=refresh"));
        Assert.assertTrue(this.requests.get(1), this.requests.get(1).contains("Bearer second"));
        Assert.assertEquals("refresh", store.get().getRefreshToken());

        // the token is valid so no further token request happens
        this.requests.clear();
        client.product().getAll(null, null, null);

        Assert.assertEquals(1, this.requests.size());
    }

    @Test
    public void testAccessTokenRequestFailed() throws Exception {
        this.status = 401;

        try {
            new Client(this.baseUrl, this.newCredentials(null)).product().getAll(null, null, null);
            Assert.fail();
        } catch (InvalidAccessTokenException e) {
            for (String request : this.requests) {
                Assert.assertTrue(request, request.startsWith("POST /token "));
            }
        }
    }

    @Test
    public void testBuildRedirectUrl() throws Exception {
        OAuth2Authenticator authenticator = new OAuth2Authenticator(this.newCredentials(new MemoryTokenStore()));

        Assert.assertEquals(this.baseUrl + "/authorize?response_type=code&client_id=id&scope=a%20b", authenticator.buildRedirectUrl(null, null, null));
    }

    private OAuth2 newCredentials(TokenStoreInterface store) {
        return new OAuth2("id", "secret", this.baseUrl + "/token", this.baseUrl + "/authorize", store, List.of("a", "b"));
    }
}
