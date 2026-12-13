/*
 * SDKgen is a powerful code generator to automatically build client SDKs for your REST API.
 * For the current version and information visit <https://sdkgen.app>
 *
 * Copyright (c) Christoph Kappestein <christoph.kappestein@gmail.com>
 *
 * For the full copyright and license information, please view the LICENSE
 * file that was distributed with this source code.
 */

package app.sdkgen.client.Authenticator;

import app.sdkgen.client.*;
import app.sdkgen.client.Credentials.HttpBasic;
import app.sdkgen.client.Credentials.OAuth2;
import app.sdkgen.client.Exception.Authenticator.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.hc.client5.http.HttpResponseException;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.entity.UrlEncodedFormEntity;
import org.apache.hc.client5.http.impl.classic.BasicHttpClientResponseHandler;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.EntityDetails;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.net.URIBuilder;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class OAuth2Authenticator implements AuthenticatorInterface {
    private static final int EXPIRE_THRESHOLD = 60 * 10;

    private final OAuth2 credentials;
    private final TokenStoreInterface tokenStore;
    private final List<String> scopes;

    public OAuth2Authenticator(OAuth2 credentials) {
        this.credentials = credentials;
        this.tokenStore = credentials.getTokenStore();
        this.scopes = credentials.getScopes();
    }

    @Override
    public void process(HttpRequest httpRequest, EntityDetails entityDetails, HttpContext httpContext) throws HttpException, IOException {
        // in case no access token can be obtained the request is aborted
        httpRequest.addHeader("Authorization", "Bearer " + this.getAccessToken());
    }

    public String buildRedirectUrl(String redirectUrl, List<String> scopes, String state) throws URISyntaxException {
        URIBuilder builder = new URIBuilder(this.credentials.getAuthorizationUrl());
        builder.addParameter("response_type", "code");
        builder.addParameter("client_id", this.credentials.getClientId());

        if (redirectUrl != null && !redirectUrl.isEmpty()) {
            builder.addParameter("redirect_uri", redirectUrl);
        }

        if (scopes != null && !scopes.isEmpty()) {
            builder.addParameter("scope", String.join(" ", scopes));
        } else if (this.scopes != null && !this.scopes.isEmpty()) {
            builder.addParameter("scope", String.join(" ", this.scopes));
        }

        if (state != null && !state.isEmpty()) {
            builder.addParameter("state", state);
        }

        return builder.toString();
    }

    public AccessToken fetchAccessTokenByCode(String code) throws AccessTokenRequestException, InvalidCredentialsException, InvalidAccessTokenException, TokenPersistException {
        try {
            HttpBasic credentials = new HttpBasic(this.credentials.getClientId(), this.credentials.getClientSecret());

            HttpPost request = new HttpPost(this.credentials.getTokenUrl());
            request.addHeader("Accept", "application/json");

            List<NameValuePair> parameters = new ArrayList<>();
            parameters.add(new BasicNameValuePair("grant_type", "authorization_code"));
            parameters.add(new BasicNameValuePair("code", code));
            request.setEntity(new UrlEncodedFormEntity(parameters, StandardCharsets.UTF_8));

            return this.request(credentials, request, null);
        } catch (InvalidAccessTokenException | AccessTokenRequestException | TokenPersistException | InvalidCredentialsException e) {
            // is already an access token exception
            throw e;
        } catch (IOException e) {
            throw new AccessTokenRequestException("Could not request access token: " + e.getMessage(), e);
        }
    }

    public AccessToken fetchAccessTokenByClientCredentials() throws AccessTokenRequestException, InvalidCredentialsException, InvalidAccessTokenException, TokenPersistException {
        try {
            HttpBasic credentials = new HttpBasic(this.credentials.getClientId(), this.credentials.getClientSecret());

            HttpPost request = new HttpPost(this.credentials.getTokenUrl());
            request.addHeader("Accept", "application/json");

            List<NameValuePair> parameters = new ArrayList<>();
            parameters.add(new BasicNameValuePair("grant_type", "client_credentials"));

            if (this.scopes != null && !this.scopes.isEmpty()) {
                parameters.add(new BasicNameValuePair("scope", String.join(" ", this.scopes)));
            }

            request.setEntity(new UrlEncodedFormEntity(parameters, StandardCharsets.UTF_8));

            return this.request(credentials, request, null);
        } catch (InvalidAccessTokenException | AccessTokenRequestException | TokenPersistException | InvalidCredentialsException e) {
            // is already an access token exception
            throw e;
        } catch (IOException e) {
            throw new AccessTokenRequestException("Could not request access token: " + e.getMessage(), e);
        }
    }

    public AccessToken fetchAccessTokenByRefresh(String refreshToken) throws AccessTokenRequestException, FoundNoAccessTokenException, InvalidCredentialsException, InvalidAccessTokenException, TokenPersistException {
        try {
            HttpBasic credentials = new HttpBasic(this.credentials.getClientId(), this.credentials.getClientSecret());

            HttpPost request = new HttpPost(this.credentials.getTokenUrl());
            request.addHeader("Accept", "application/json");

            List<NameValuePair> parameters = new ArrayList<>();
            parameters.add(new BasicNameValuePair("grant_type", "refresh_token"));
            parameters.add(new BasicNameValuePair("refresh_token", refreshToken));
            request.setEntity(new UrlEncodedFormEntity(parameters, StandardCharsets.UTF_8));

            // the server may not issue a new refresh token, in this case we keep the current one
            return this.request(credentials, request, refreshToken);
        } catch (InvalidAccessTokenException | AccessTokenRequestException | TokenPersistException | InvalidCredentialsException e) {
            // is already an access token exception
            throw e;
        } catch (IOException e) {
            throw new AccessTokenRequestException("Could not request access token: " + e.getMessage(), e);
        }
    }

    protected String getAccessToken(boolean automaticRefresh, int expireThreshold) throws AccessTokenRequestException, FoundNoAccessTokenException, InvalidAccessTokenException, TokenPersistException, InvalidCredentialsException {
        long timestamp = System.currentTimeMillis() / 1000;

        AccessToken accessToken = this.tokenStore.get();
        if (accessToken == null) {
            // a new token is always used, even if it expires soon
            accessToken = this.fetchAccessTokenByClientCredentials();
            if (accessToken == null) {
                throw new FoundNoAccessTokenException("Found no access token, please obtain an access token before making a request");
            }

            return accessToken.getAccessToken();
        }

        if (accessToken.getExpiresInTimestamp() > (timestamp + expireThreshold)) {
            return accessToken.getAccessToken();
        }

        if (automaticRefresh && accessToken.hasRefreshToken()) {
            accessToken = this.fetchAccessTokenByRefresh(accessToken.getRefreshToken());
        } else {
            accessToken = this.fetchAccessTokenByClientCredentials();
        }

        return accessToken.getAccessToken();
    }

    protected String getAccessToken() throws FoundNoAccessTokenException, AccessTokenRequestException, InvalidAccessTokenException, TokenPersistException, InvalidCredentialsException {
        return this.getAccessToken(true, EXPIRE_THRESHOLD);
    }

    private AccessToken parseTokenResponse(String body, String currentRefreshToken) throws TokenPersistException, AccessTokenRequestException, InvalidAccessTokenException {
        AccessToken token;
        try {
            token = (new ObjectMapper()).readValue(body, AccessToken.class);
        } catch (IOException e) {
            throw new InvalidAccessTokenException("Could not parse access token response " + e.getMessage());
        }

        if (token.getAccessToken() == null || token.getAccessToken().isEmpty()) {
            throw new InvalidAccessTokenException("The token response contains no access token");
        }

        // the lifetime is stored as timestamp since we need to know later on whether the token is expired
        int expiresIn = token.getExpiresIn() > 0 ? Math.toIntExact(token.getExpiresInTimestamp()) : 0;
        String refreshToken = token.hasRefreshToken() ? token.getRefreshToken() : currentRefreshToken;

        token = new AccessToken(token.getAccessToken(), token.getTokenType(), expiresIn, refreshToken, token.getScope());

        this.tokenStore.persist(token);

        return token;
    }

    private CloseableHttpClient newHttpClient(CredentialsInterface credentials) throws InvalidCredentialsException {
        return (new HttpClientFactory(AuthenticatorFactory.factory(credentials))).factory();
    }

    private AccessToken request(CredentialsInterface credentials, HttpPost request, String currentRefreshToken) throws InvalidCredentialsException, IOException, TokenPersistException, AccessTokenRequestException, InvalidAccessTokenException {
        try (CloseableHttpClient httpClient = this.newHttpClient(credentials)) {
            String response = httpClient.execute(request, new BasicHttpClientResponseHandler());

            return this.parseTokenResponse(response, currentRefreshToken);
        } catch (HttpResponseException e) {
            throw new InvalidAccessTokenException("Could not obtain access token, received a non successful status code: " + e.getStatusCode());
        }
    }
}
