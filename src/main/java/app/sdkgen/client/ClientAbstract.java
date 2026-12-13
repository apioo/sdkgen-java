/*
 * SDKgen is a powerful code generator to automatically build client SDKs for your REST API.
 * For the current version and information visit <https://sdkgen.app>
 *
 * Copyright (c) Christoph Kappestein <christoph.kappestein@gmail.com>
 *
 * For the full copyright and license information, please view the LICENSE
 * file that was distributed with this source code.
 */

package app.sdkgen.client;

import app.sdkgen.client.Credentials.Anonymous;
import app.sdkgen.client.Exception.Authenticator.InvalidCredentialsException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.apache.hc.client5.http.classic.HttpClient;

public abstract class ClientAbstract {
    public static final String USER_AGENT = "SDKgen";

    protected AuthenticatorInterface authenticator;
    protected HttpClient httpClient;
    protected ObjectMapper objectMapper;
    protected Parser parser;

    public ClientAbstract(String baseUrl, CredentialsInterface credentials, String version) throws InvalidCredentialsException {
        this.authenticator = AuthenticatorFactory.factory(credentials);
        this.httpClient = (new HttpClientFactory(this.authenticator, version)).factory();
        this.objectMapper = (new ObjectMapper())
            .findAndRegisterModules()
            // properties which are not set are not sent to the server
            .setSerializationInclusion(JsonInclude.Include.NON_NULL)
            // dates are represented as ISO 8601 strings and keep their offset
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        this.parser = new Parser(baseUrl, this.objectMapper);
    }

    public ClientAbstract(String baseUrl, CredentialsInterface credentials) throws InvalidCredentialsException {
        this(baseUrl, credentials, null);
    }

    public ClientAbstract(String baseUrl) throws InvalidCredentialsException {
        this(baseUrl, new Anonymous());
    }

    public AuthenticatorInterface getAuthenticator() {
        return this.authenticator;
    }
}
