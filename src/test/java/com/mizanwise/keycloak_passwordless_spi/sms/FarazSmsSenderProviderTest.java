package com.mizanwise.keycloak_passwordless_spi.sms;

import junit.framework.TestCase;

import java.util.HashMap;
import java.util.Map;

public class FarazSmsSenderProviderTest extends TestCase {

    public FarazSmsSenderProviderTest(String testName) {
        super(testName);
    }

    public void testFactoryResolvesFarazProvider() {
        Map<String, String> cfg = new HashMap<>();
        SmsSenderProvider provider = SmsSenderProviderFactory.getInstance("faraz", cfg);
        assertTrue(provider instanceof FarazSmsSenderProvider);
    }

    public void testFactoryResolvesFarazFromDefaultConfig() {
        Map<String, String> cfg = new HashMap<>();
        cfg.put("otp.default_provider.sms", "FARAZ");
        SmsSenderProvider provider = SmsSenderProviderFactory.getInstance(null, cfg);
        assertTrue(provider instanceof FarazSmsSenderProvider);
    }

    public void testPatternBodyUsesOfficialFarazFields() {
        String body = FarazSmsSenderProvider.buildPatternBody(
                "SJ3FgPrE0C",
                "50002178584000",
                "09120000000",
                "code",
                "123456",
                "english"
        );
        assertEquals(
                "{\"code\":\"SJ3FgPrE0C\",\"recipient\":\"09120000000\",\"attributes\":{\"code\":\"123456\"},"
                        + "\"line_number\":\"50002178584000\",\"number_format\":\"english\"}",
                body
        );
    }

    public void testSimpleBodyUsesOfficialFarazFields() {
        String body = FarazSmsSenderProvider.buildSimpleBody(
                "Your code is 123456",
                "50002178584000",
                "09120000000",
                "english"
        );
        assertEquals(
                "{\"text\":\"Your code is 123456\",\"recipients\":[\"09120000000\"],"
                        + "\"line_number\":\"50002178584000\",\"number_format\":\"english\"}",
                body
        );
    }

    public void testNormalizePhoneAcceptsCommonIranianFormats() {
        assertEquals("09120000000", FarazSmsSenderProvider.normalizePhone("09120000000"));
        assertEquals("09120000000", FarazSmsSenderProvider.normalizePhone("+989120000000"));
        assertEquals("09120000000", FarazSmsSenderProvider.normalizePhone("989120000000"));
        assertEquals("09120000000", FarazSmsSenderProvider.normalizePhone("9120000000"));
    }

    public void testExtractOtpFromRenderedTemplate() {
        assertEquals("123456", FarazSmsSenderProvider.extractOtp("Your code is 123456"));
        assertEquals("654321", FarazSmsSenderProvider.extractOtp("654321"));
    }

    public void testJsonEscapeQuotesAndBackslashes() {
        assertEquals("a\\\"b\\\\c", FarazSmsSenderProvider.jsonEscape("a\"b\\c"));
    }

    public void testErrorPayloadDetection() {
        assertTrue(FarazSmsSenderProvider.isErrorPayload("{\"status\":\"error\",\"message\":\"Unauthorized\"}"));
        assertTrue(!FarazSmsSenderProvider.isErrorPayload("{\"status\":\"success\",\"message\":\"\"}"));
    }
}
