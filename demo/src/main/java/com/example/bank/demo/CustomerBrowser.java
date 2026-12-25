package com.example.bank.demo;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Does what Maya does in her browser: opens the authorization URL, signs in, and ticks the scopes
 * she approves. It clicks through the bank's real pages. Nothing on the server is bypassed.
 */
public class CustomerBrowser {

    private static final Pattern HIDDEN = Pattern.compile("<input[^>]*type=\"hidden\"[^>]*>");
    private static final Pattern ATTRIBUTE = Pattern.compile("(name|value)=\"([^\"]*)\"");

    private final HttpClient client = HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    /** @return the redirect back to the personal agent */
    public URI signInAndApprove(String authorizationUrl, List<String> approvedScopes) {
        Page loginPage = open(URI.create(authorizationUrl));
        Map<String, String> login = hiddenFields(loginPage.html());
        login.put("username", "maya");
        login.put("password", "password");
        Page consentPage = submit(loginPage.uri(), List.of(Http.encode(login)));

        List<String> consent = new ArrayList<>(List.of(Http.encode(hiddenFields(consentPage.html()))));
        approvedScopes.forEach(scope -> consent.add(Http.encode(Map.of("scope", scope))));
        return submit(URI.create(authorizationUrl.substring(0, authorizationUrl.indexOf('?'))), consent).uri();
    }

    private record Page(URI uri, String html) {
    }

    private Page open(URI uri) {
        return follow(HttpRequest.newBuilder(uri).header("Accept", "text/html").GET());
    }

    private Page submit(URI uri, List<String> fields) {
        return follow(HttpRequest.newBuilder(uri).header("Accept", "text/html")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(String.join("&", fields))));
    }

    private Page follow(HttpRequest.Builder request) {
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 3) {
                return new Page(response.uri(), response.body());
            }
            URI next = response.uri().resolve(response.headers().firstValue("Location").orElseThrow());
            // A redirect to the agent ends the browser's part of the job.
            return next.toString().startsWith(PersonalAgent.REDIRECT_URI) ? new Page(next, "") : open(next);
        }
        catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private static Map<String, String> hiddenFields(String html) {
        Map<String, String> fields = new LinkedHashMap<>();
        Matcher input = HIDDEN.matcher(html);
        while (input.find()) {
            Map<String, String> attributes = new LinkedHashMap<>();
            Matcher attribute = ATTRIBUTE.matcher(input.group());
            while (attribute.find()) {
                attributes.put(attribute.group(1), attribute.group(2));
            }
            fields.put(attributes.get("name"), attributes.getOrDefault("value", ""));
        }
        return fields;
    }
}
