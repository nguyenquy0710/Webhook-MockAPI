package vn.autobot.webhook.utils;

import javax.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Template variables with generated values: {{random.*}} and {{now.*}}.
 * Every render of one request yields the same values, so the stored log matches the response.
 */
public final class TemplateRandom {

  static final String SEED_ATTR = TemplateRandom.class.getName() + ".seed";
  static final String NOW_ATTR = TemplateRandom.class.getName() + ".now";

  private static final Pattern CALL = Pattern.compile("([A-Za-z0-9]+\\.[A-Za-z0-9]+)(?:\\((.*)\\))?");
  private static final int MAX_LENGTH = 1000;
  private static final String ALNUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  private static final String LOWER_ALNUM = "abcdefghijklmnopqrstuvwxyz0123456789";
  private static final String HEX = "0123456789abcdef";
  private static final List<String> USER_AGENTS = List.of(
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
      "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0",
      "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15",
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0",
      "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
      "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1",
      "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
      "curl/8.5.0",
      "PostmanRuntime/7.43.0");

  private final Random random;
  private final long nowMs;

  private TemplateRandom(long seed, long nowMs) {
    this.random = new Random(seed);
    this.nowMs = nowMs;
  }

  /** Generator for one render; the seed and clock are kept on the request for later renders. */
  public static TemplateRandom forRequest(HttpServletRequest request) {
    Object seed = request.getAttribute(SEED_ATTR);
    Object now = request.getAttribute(NOW_ATTR);
    if (!(seed instanceof Long) || !(now instanceof Long)) {
      seed = ThreadLocalRandom.current().nextLong();
      now = System.currentTimeMillis();
      request.setAttribute(SEED_ATTR, seed);
      request.setAttribute(NOW_ATTR, now);
    }
    return new TemplateRandom((Long) seed, (Long) now);
  }

  public static boolean handles(String expr) {
    return expr.startsWith("random.") || expr.startsWith("now.");
  }

  /** Value of the expression, or null when the name is unknown or its arguments are invalid. */
  public String resolve(String expr) {
    Matcher m = CALL.matcher(expr.trim());
    if (!m.matches()) {
      return null;
    }
    String[] args = m.group(2) == null ? new String[0]
        : Arrays.stream(m.group(2).split(";", -1)).map(String::trim).toArray(String[]::new);
    try {
      switch (m.group(1)) {
        case "random.number": return number(args);
        case "random.float": return decimal(args);
        case "random.enum": return pick(args);
        case "random.boolean": return String.valueOf(random.nextBoolean());
        case "random.ipv4": return ipv4();
        case "random.ipv6": return ipv6();
        case "random.userAgent": return USER_AGENTS.get(random.nextInt(USER_AGENTS.size()));
        case "random.uuid": return uuid4().toString();
        case "random.uuid7": return uuid7().toString();
        case "random.string": return chars(ALNUM, length(args));
        case "random.hex": return chars(HEX, length(args));
        case "random.email": return chars(LOWER_ALNUM, 10) + "@example.com";
        case "now.iso": return Instant.ofEpochMilli(nowMs).toString();
        case "now.epoch": return String.valueOf(nowMs / 1000);
        case "now.epochMs": return String.valueOf(nowMs);
        default: return null;
      }
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private String number(String[] args) {
    if (args.length != 2) {
      throw new IllegalArgumentException();
    }
    long min = Long.parseLong(args[0]);
    long max = Long.parseLong(args[1]);
    if (min > max || max == Long.MAX_VALUE) {
      throw new IllegalArgumentException();
    }
    return String.valueOf(min == max ? min : random.nextLong(min, max + 1));
  }

  private String decimal(String[] args) {
    if (args.length != 2 && args.length != 3) {
      throw new IllegalArgumentException();
    }
    double min = Double.parseDouble(args[0]);
    double max = Double.parseDouble(args[1]);
    int scale = args.length == 3 ? Integer.parseInt(args[2]) : 2;
    if (Double.isNaN(min) || Double.isNaN(max) || min > max || Double.isInfinite(max - min) || scale < 0 || scale > 10) {
      throw new IllegalArgumentException();
    }
    double value = min == max ? min : random.nextDouble(min, max);
    // [quynh] RoundingMode.DOWN keeps the rounded value inside the range
    return BigDecimal.valueOf(value).setScale(scale, RoundingMode.DOWN).toPlainString();
  }

  private String pick(String[] args) {
    if (args.length == 0 || Arrays.stream(args).allMatch(String::isEmpty)) {
      throw new IllegalArgumentException();
    }
    return args[random.nextInt(args.length)];
  }

  private String ipv4() {
    return (1 + random.nextInt(223)) + "." + random.nextInt(256) + "." + random.nextInt(256) + "." + (1 + random.nextInt(254));
  }

  private String ipv6() {
    return IntStream.range(0, 8).mapToObj(i -> Integer.toHexString(random.nextInt(0x10000)))
        .collect(Collectors.joining(":"));
  }

  private UUID uuid4() {
    long msb = (random.nextLong() & ~0xF000L) | 0x4000L;
    long lsb = (random.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
    return new UUID(msb, lsb);
  }

  /** RFC 9562 version 7: 48-bit Unix milliseconds, then random bits. */
  private UUID uuid7() {
    long msb = (nowMs << 16) | 0x7000L | random.nextInt(0x1000);
    long lsb = (random.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
    return new UUID(msb, lsb);
  }

  private static int length(String[] args) {
    if (args.length == 0) {
      return 16;
    }
    int n = Integer.parseInt(args[0]);
    if (args.length > 1 || n < 1 || n > MAX_LENGTH) {
      throw new IllegalArgumentException();
    }
    return n;
  }

  private String chars(String alphabet, int n) {
    StringBuilder sb = new StringBuilder(n);
    for (int i = 0; i < n; i++) {
      sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
    }
    return sb.toString();
  }
}
