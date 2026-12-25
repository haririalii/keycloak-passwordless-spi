package com.mizanwise.keycloak_passwordless_spi.sms;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.mizanwise.keycloak_passwordless_spi.OtpAuthenticatorFactory.PROP_SMS_FARAZ_API_KEY;
import static com.mizanwise.keycloak_passwordless_spi.OtpAuthenticatorFactory.PROP_SMS_FARAZ_NUMBER_FORMAT;
import static com.mizanwise.keycloak_passwordless_spi.OtpAuthenticatorFactory.PROP_SMS_FARAZ_PATTERN_CODE;
import static com.mizanwise.keycloak_passwordless_spi.OtpAuthenticatorFactory.PROP_SMS_FARAZ_PATTERN_VARIABLE;
import static com.mizanwise.keycloak_passwordless_spi.OtpAuthenticatorFactory.PROP_SMS_FARAZ_SENDER;

/**
 * SMS sender backed by a direct HTTP call to the Faraz SMS REST API.
 * Pattern send is used for OTP when a pattern code is configured; otherwise
 * the simple SMS endpoint is used as a fallback.
 *
 * @see <a href="https://docs.farazsms.com">Faraz SMS Web Service docs</a>
 */
public class FarazSmsSenderProvider implements SmsSenderProvider {
    private static final Logger LOG = Logger.getLogger(FarazSmsSenderProvider.class.getName());

    static final String BASE_URL = "https://api.iranpayamak.com";
    static final String PATTERN_PATH = "/ws/v1/sms/pattern";
    static final String SIMPLE_PATH = "/ws/v1/sms/simple";
    static final String DEFAULT_PATTERN_VARIABLE = "code";
    static final String DEFAULT_NUMBER_FORMAT = "english";

    private static final Pattern OTP_DIGITS = Pattern.compile("\\d{4,8}");

    private final String apiKey;
    private final String sender;
    private final String patternCode;
    private final String patternVariable;
    private final String numberFormat;

    public FarazSmsSenderProvider(Map<String, String> cfg) {
        this.apiKey = cfg.getOrDefault(PROP_SMS_FARAZ_API_KEY, "");
        this.sender = cfg.getOrDefault(PROP_SMS_FARAZ_SENDER, "");
        this.patternCode = cfg.getOrDefault(PROP_SMS_FARAZ_PATTERN_CODE, "");
        this.patternVariable = cfg.getOrDefault(PROP_SMS_FARAZ_PATTERN_VARIABLE, DEFAULT_PATTERN_VARIABLE);
        this.numberFormat = cfg.getOrDefault(PROP_SMS_FARAZ_NUMBER_FORMAT, DEFAULT_NUMBER_FORMAT);
    }

    @Override
    public void sendSms(String phoneNumber, String message) {
        if (hasPatternCode()) {
            sendPattern(phoneNumber, patternCode, extractOtp(message));
        } else {
            sendSimple(phoneNumber, message);
        }
    }

    @Override
    public void sendSmsTemplate(String phoneNumber, String templateName, Object... args) {
        String code = (templateName != null && !templateName.isEmpty()) ? templateName : patternCode;
        String otp = (args != null && args.length > 0 && args[0] != null) ? String.valueOf(args[0]) : "";
        sendPattern(phoneNumber, code, otp);
    }

    private boolean hasPatternCode() {
        return patternCode != null && !patternCode.isEmpty();
    }

    private void sendPattern(String phoneNumber, String code, String otp) {
        String body = buildPatternBody(
                code,
                sender,
                normalizePhone(phoneNumber),
                patternVariable,
                otp,
                numberFormat
        );
        post(PATTERN_PATH, body);
    }

    private void sendSimple(String phoneNumber, String message) {
        String body = buildSimpleBody(
                message,
                sender,
                normalizePhone(phoneNumber),
                numberFormat
        );
        post(SIMPLE_PATH, body);
    }

    private void post(String path, String body) {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + path))
                    .header("Api-Key", apiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            LOG.info("Faraz SMS response code: "
                    + response.statusCode() + ", body: " + response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("Non-success from Faraz SMS: " + response.body());
            }
            if (isErrorPayload(response.body())) {
                throw new IOException("Faraz SMS returned an error: " + response.body());
            }
        } catch (IOException | InterruptedException e) {
            LOG.severe("Failed to send SMS via Faraz SMS: " + e.getMessage());
            throw new RuntimeException("Faraz SMS sendSms failed", e);
        }
    }

    static String buildPatternBody(String code, String lineNumber, String recipient,
                                   String variableName, String otp, String numberFormat) {
        return "{"
                + "\"code\":\"" + jsonEscape(code) + "\","
                + "\"recipient\":\"" + jsonEscape(recipient) + "\","
                + "\"attributes\":{\"" + jsonEscape(variableName) + "\":\"" + jsonEscape(otp) + "\"},"
                + "\"line_number\":\"" + jsonEscape(lineNumber) + "\","
                + "\"number_format\":\"" + jsonEscape(numberFormat) + "\""
                + "}";
    }

    static String buildSimpleBody(String text, String lineNumber, String recipient, String numberFormat) {
        return "{"
                + "\"text\":\"" + jsonEscape(text) + "\","
                + "\"recipients\":[\"" + jsonEscape(recipient) + "\"],"
                + "\"line_number\":\"" + jsonEscape(lineNumber) + "\","
                + "\"number_format\":\"" + jsonEscape(numberFormat) + "\""
                + "}";
    }

    static String normalizePhone(String phoneNumber) {
        if (phoneNumber == null) {
            return "";
        }
        String digits = phoneNumber.replaceAll("\\D", "");
        if (digits.startsWith("0098") && digits.length() >= 14) {
            digits = digits.substring(4);
        } else if (digits.startsWith("98") && digits.length() == 12) {
            digits = digits.substring(2);
        }
        if (digits.length() == 10 && digits.startsWith("9")) {
            digits = "0" + digits;
        }
        return digits;
    }

    static String extractOtp(String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        Matcher matcher = OTP_DIGITS.matcher(message);
        String last = null;
        while (matcher.find()) {
            last = matcher.group();
        }
        return last != null ? last : message;
    }

    static String jsonEscape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    escaped.append("\\\"");
                    break;
                case '\\':
                    escaped.append("\\\\");
                    break;
                case '\b':
                    escaped.append("\\b");
                    break;
                case '\f':
                    escaped.append("\\f");
                    break;
                case '\n':
                    escaped.append("\\n");
                    break;
                case '\r':
                    escaped.append("\\r");
                    break;
                case '\t':
                    escaped.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
            }
        }
        return escaped.toString();
    }

    static boolean isErrorPayload(String body) {
        if (body == null || body.isEmpty()) {
            return false;
        }
        String compact = body.replaceAll("\\s+", "").toLowerCase();
        return compact.contains("\"status\":\"error\"");
    }
}
