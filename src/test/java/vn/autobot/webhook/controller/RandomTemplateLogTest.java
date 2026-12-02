package vn.autobot.webhook.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import vn.autobot.webhook.dto.ApiConfigDto;
import vn.autobot.webhook.dto.RegisterRequestDto;
import vn.autobot.webhook.model.RequestLog;
import vn.autobot.webhook.model.User;
import vn.autobot.webhook.repository.RequestLogRepository;
import vn.autobot.webhook.service.ApiMockService;
import vn.autobot.webhook.service.UserService;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The stored log is rendered a second time, from the masked request; random values must still match
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:random-template;DB_CLOSE_DELAY=-1"})
class RandomTemplateLogTest {

  @Autowired
  private TestRestTemplate rest;
  @Autowired
  private UserService users;
  @Autowired
  private ApiMockService mocks;
  @Autowired
  private RequestLogRepository logs;

  @Test
  void loggedResponseMatchesTheReturnedOne() throws Exception {
    if (!users.existsByUsername("rnd")) {
      users.registerUser(new RegisterRequestDto("rnd", "secret123", "secret123", "rnd@example.com"));
    }
    User user = users.findByUsername("rnd");
    ObjectMapper json = new ObjectMapper();

    for (int delay : new int[] {0, 50}) {
      String path = "/random" + delay;
      ApiConfigDto dto = new ApiConfigDto();
      dto.setPath(path);
      dto.setMethod("GET");
      dto.setContentType("application/json");
      dto.setStatusCode(200);
      dto.setDelayMs(delay);
      dto.setResponseBody("{\"id\":\"{{random.uuid7}}\",\"n\":{{random.number(1;1000000)}},\"ip\":\"{{random.ipv4}}\","
          + "\"at\":{{now.epochMs}},\"auth\":\"{{headers.authorization}}\"}");
      mocks.saveApiConfig("rnd", dto);

      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Bearer S3CR3T");
      ResponseEntity<String> response = rest.exchange("/api/@rnd" + path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
      JsonNode returned = json.readTree(response.getBody());
      assertTrue(returned.get("n").isNumber(), response.getBody());
      assertEquals("Bearer S3CR3T", returned.get("auth").asText());

      RequestLog log = waitForLog(user, "/api/@rnd" + path);
      JsonNode stored = json.readTree(log.getResponseBody());
      for (String field : new String[] {"id", "n", "ip", "at"}) {
        assertEquals(returned.get(field), stored.get(field), field);
      }
      assertEquals("***", stored.get("auth").asText());
    }
  }

  private RequestLog waitForLog(User user, String path) throws InterruptedException {
    for (int i = 0; i < 50; i++) {
      List<RequestLog> found = logs.findByUser(user);
      Optional<RequestLog> log = found.stream().filter(l -> path.equals(l.getPath())).findFirst();
      if (log.isPresent()) {
        return log.get();
      }
      Thread.sleep(100);
    }
    throw new AssertionError("no log for " + path);
  }
}
