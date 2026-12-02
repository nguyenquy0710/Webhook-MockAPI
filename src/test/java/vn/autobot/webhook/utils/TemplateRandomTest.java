package vn.autobot.webhook.utils;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemplateRandomTest {

  private static String render(String template) {
    return RequestUtils.applyTemplate(template, new MockHttpServletRequest("GET", "/x"), 200);
  }

  private static void repeat(Runnable check) {
    for (int i = 0; i < 200; i++) {
      check.run();
    }
  }

  @Test
  void numberStaysInItsInclusiveRange() {
    repeat(() -> {
      long n = Long.parseLong(render("{{random.number(-2;3)}}"));
      assertTrue(n >= -2 && n <= 3, String.valueOf(n));
    });
    assertEquals("7", render("{{random.number(7;7)}}"));
  }

  @Test
  void floatHasItsScaleAndRange() {
    repeat(() -> {
      String s = render("{{random.float(1.5;2;3)}}");
      double d = Double.parseDouble(s);
      assertTrue(s.matches("\\d\\.\\d{3}") && d >= 1.5 && d <= 2, s);
    });
  }

  @Test
  void enumPicksOneOfItsValues() {
    repeat(() -> assertTrue(List.of("PAID", "FAILED", "PENDING").contains(render("{{random.enum(PAID; FAILED;PENDING)}}"))));
  }

  @Test
  void formatsAreValid() {
    repeat(() -> {
      String ip = render("{{random.ipv4}}");
      assertTrue(ip.matches("(\\d{1,3}\\.){3}\\d{1,3}"), ip);
      for (String part : ip.split("\\.")) {
        assertTrue(Integer.parseInt(part) <= 255, ip);
      }
      assertTrue(render("{{random.ipv6}}").matches("([0-9a-f]{1,4}:){7}[0-9a-f]{1,4}"));
      assertTrue(render("{{random.boolean}}").matches("true|false"));
      assertTrue(render("{{random.string(12)}}").matches("[A-Za-z0-9]{12}"));
      assertTrue(render("{{random.hex}}").matches("[0-9a-f]{16}"));
      assertTrue(render("{{random.email}}").matches("[a-z0-9]{10}@example\\.com"));
      assertTrue(render("{{random.userAgent}}").length() > 5);
      UUID v4 = UUID.fromString(render("{{random.uuid}}"));
      assertEquals(4, v4.version());
      assertEquals(2, v4.variant());
    });
  }

  @Test
  void uuid7CarriesTheRequestTime() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
    String[] parts = RequestUtils.applyTemplate("{{random.uuid7}}|{{now.epochMs}}|{{now.iso}}|{{now.epoch}}", request, 200).split("\\|");
    UUID uuid = UUID.fromString(parts[0]);
    long ms = Long.parseLong(parts[1]);

    assertEquals(7, uuid.version());
    assertEquals(2, uuid.variant());
    assertEquals(ms, uuid.getMostSignificantBits() >>> 16);
    assertEquals(Instant.ofEpochMilli(ms).toString(), parts[2]);
    assertEquals(String.valueOf(ms / 1000), parts[3]);
  }

  @Test
  void invalidArgumentsKeepTheVariable() {
    for (String bad : new String[] {"{{random.number(5;1)}}", "{{random.number(a;b)}}", "{{random.number(1)}}",
        "{{random.enum()}}", "{{random.string(0)}}", "{{random.hex(5000)}}", "{{random.float(2;1)}}", "{{random.float(NaN;1)}}", "{{random.nope}}",
        "{{now.later}}"}) {
      assertEquals(bad, render(bad));
    }
  }

  @Test
  void everyRenderOfOneRequestYieldsTheSameValues() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
    String template = "{\"id\":\"{{random.uuid7}}\",\"n\":{{random.number(1;1000000)}},\"m\":\"{{method}}\"}";

    String first = RequestUtils.applyTemplate(template, request, 200);

    assertEquals(first, RequestUtils.applyTemplate(template, request, 200));
    assertTrue(first.endsWith("\"m\":\"GET\"}"), first);
  }
}
