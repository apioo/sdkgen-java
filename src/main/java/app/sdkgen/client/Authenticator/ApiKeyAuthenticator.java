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

import app.sdkgen.client.AuthenticatorInterface;
import app.sdkgen.client.Credentials.ApiKey;
import org.apache.hc.core5.http.EntityDetails;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.protocol.HttpContext;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class ApiKeyAuthenticator implements AuthenticatorInterface {

    private final ApiKey credentials;

    public ApiKeyAuthenticator(ApiKey credentials) {
        this.credentials = credentials;
    }

    @Override
    public void process(HttpRequest httpRequest, EntityDetails entityDetails, HttpContext httpContext) {
        if ("query".equals(this.credentials.getIn())) {
            String path = httpRequest.getPath();
            String separator = path.contains("?") ? "&" : "?";
            httpRequest.setPath(path + separator + this.encode(this.credentials.getName()) + "=" + this.encode(this.credentials.getToken()));
        } else {
            httpRequest.addHeader(this.credentials.getName(), this.credentials.getToken());
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
