---
mode: pre
type: bug-fix
status: done
priority: high
complexity: high
impact: high
related_issues: [QUYIT-1121]
related_prs: [#54]
estimated_hours: 38.5
time_spent_hours: 0.5
completed_date: 2026-12-02
assign_tasks: false
---

# Kế hoạch: Khắc phục các phát hiện bảo mật (báo cáo 2026-11-25)

> **Ngày lập:** 2026-11-25
> **Scope dự kiến:** `config/`, `controller/`, `service/`, `templates/`, `static/js/`, `application.properties`, `docker-compose.yml`, test, `README.md`, `SECURITY.md`; phần hạ tầng làm ngoài repo
> **Không commit/push file này trước khi bước 1–2 đã lên production**: nó mô tả lỗ hổng chưa vá.

## 1. Bối cảnh

Báo cáo pentest hộp đen (nằm trong `draft/security/`, không commit) nêu R-01 → R-10. Plan này dựa trên đối chiếu source nhánh `coding` (`17404a7`). Đã kiểm chứng trên bản chạy local (mục 1.4); không probe production. Giả định production chạy cùng code.

Đường dẫn dưới đây tính từ `src/main/java/vn/autobot/webhook/` nếu không ghi khác.

### 1.1 Kết quả xác minh R-01 → R-10

| Mã | Kết luận | Mức (báo cáo → đánh giá lại) | Bằng chứng | Nguyên nhân gốc |
|---|---|---|---|---|
| R-01 | Xác nhận | High → High | `config/WebConfig.java:11-17`, `config/WebSocketConfig.java` (`setAllowedOriginPatterns`) | CORS `/**` cho mọi origin kèm credentials. Trình duyệt mặc định `SameSite=Lax` chặn phần lớn kịch bản khác site; vẫn khai thác được từ subdomain cùng site và trình duyệt không áp Lax mặc định |
| R-02 | Xác nhận | High → High | `config/SecurityConfig.java:24` | `csrf().disable()` toàn app. Phạm vi rộng hơn 4 route báo cáo: mọi POST của admin, xoá config, xoá log, `DELETE /api/logs`. Điều kiện trình duyệt như R-01 |
| R-03 | Xác nhận | Medium → Medium | `service/RequestLogService.java:71-90,100-124`; chỉ MCP che: `service/McpService.java:365` | Lưu nguyên header và curl. Còn lộ qua trang `/view`, Excel (`:300,305`) và response đã render template. MCP cũng chỉ che header, không che `queryParams`/body |
| R-04 | Xác nhận | Medium → Medium | `config/SecurityConfig.java:28`, `controller/SwaggerUiController.java:26-42`, `service/SwaggerService.java:69-75` | `/swagger/**` permitAll. Thêm: `GET .../generate` cho anonymous ghi file; file cache không đổi khi config đổi và còn sau khi xoá user. Oracle thứ hai: `controller/ApiMockController.java` (hai thông điệp 404 khác nhau) |
| R-05 | Một phần (app + hạ tầng) | Medium → Medium | `resources/application.properties` không có `server.forward-headers-strategy` hay cookie `secure` | App không biết request gốc là HTTPS: `Location` ra `http://`, và HSTS mặc định của Spring Security không được gửi. Redirect HTTP→HTTPS là việc của proxy |
| R-06 | Xác nhận | Low → Low | `service/RequestLogService.java:48-52`, `service/FailureSimulationService.java:112-115` | Lấy phần tử đầu của `X-Forwarded-For`; thiếu header thì lưu `null`. Ý trong báo cáo rằng `/mcp-activity` hiện IP giả: chưa thấy bằng chứng trong source (chỉ lưu User-Agent) |
| R-07 | Một phần | Low → Low | `controller/RequestLogController.java:24-31,38,52`, `service/UserService.java:66-69` | `sort` không whitelist, `userDetails` null gây NPE, "User not found" là `RuntimeException`. **Không đúng:** `size` ở `/api/logs` không giới hạn (Spring Data mặc định trần 2000). **Đúng ở chỗ khác:** `controller/WebhookViewController.java:181`, `controller/AdminController.java:193` (size không trần, giá trị ≤ 0 gây 500), `controller/ApiConfigController.java:39` (chia cho 0) |
| R-08 | Xác nhận | Low → Medium | `config/SecurityConfig.java:32-35`, `controller/AuthController.java` `/register` | Không giới hạn nào ở app. Nâng mức vì admin mặc định tồn tại (`service/DataInitializationService.java:31-36`) |
| R-09 | Xác nhận | Thông tin → Low | `templates/fragments/header.html:32-45`, `footer.html:33-41`, `swagger-ui.html:8-15` | Không SRI, không CSP; `swagger-ui-dist` và `sockjs-client@1` không pin đủ phiên bản. 15 template có script/style/handler inline |
| R-10 | Một phần | Thông tin → Low | `dto/RegisterRequestDto.java`, `ChangePasswordRequestDto.java`, `CreateUserRequestDto.java` (`min = 6`); `config/SecurityConfig.java:39`, `controller/AuthController.java:80` | Min là **6**, không phải 8 như báo cáo. GET `/logout`: đúng. Cookie rác và header tên instance: không có trong repo → **ngoài repo** |

### 1.2 Các mục báo cáo ghi "chưa kết luận"

| Mục | Kết luận | Bằng chứng |
|---|---|---|
| Mass assignment `/api-configs` | Không phải lỗ hổng: DTO không có field chủ sở hữu, field copy tường minh, `id` có kiểm tra chủ | `service/ApiMockService.java:41-65` |
| `DELETE /api/logs/@{user}` trả 500 | Với chủ tài khoản, code **xoá thật toàn bộ log**; 500 giải thích được khi anonymous (NPE). Nguyên nhân nếu là chủ: chưa xác định | `controller/RequestLogController.java:49-58` |
| STOMP | Xác nhận, Low: user đã đăng nhập subscribe được topic của người khác, chỉ lộ số lượng và thời điểm | `config/WebSocketConfig.java`, `service/WebSocketService.java:36` |

### 1.3 Phát hiện mới khi đọc source (báo cáo bỏ sót)

| Mã | Mức | Vấn đề | Bằng chứng |
|---|---|---|---|
| N-01 | **High** | `GET /view/@{username}` **không kiểm tra chủ**: mọi user đăng nhập đọc được log (header, body, curl) của user khác | `controller/WebhookViewController.java:172-198` |
| N-02 | **High** | Mock endpoint trả HTML do user định nghĩa trên **cùng origin** với dashboard: script chạy với phiên của nạn nhân, vô hiệu hoá bản vá R-01/R-02 | `service/ApiMockService.java:236-268` (body không phải JSON trả nguyên văn, Content-Type tuỳ ý) |
| N-03 | **High nếu truy cập được** | H2 console bật mặc định, permitAll, mật khẩu DB nằm trong repo. Hiện chỉ dựa vào chặn remote; tin header IP giả mạo được (bước 4) có thể làm mất lớp chặn này | `config/SecurityConfig.java:28`, `resources/application.properties` |
| N-04 | Medium | Restore backup bỏ qua validation, `delayMs` không trần; mỗi request mock có delay tạo một thread → cạn thread. Mục "có cap" của báo cáo chỉ đúng với form | `service/ApiConfigService.java:76-97`, `service/ApiMockService.java:160` |
| N-05 | Low | `curl` trong log không escape `'` ở header/URL: copy rồi chạy có thể thực thi lệnh do người gọi cài | `service/RequestLogService.java:108,121` |
| N-06 | Low | Đổi mật khẩu không so `confirmPassword` phía server | `controller/AuthController.java:95-113` |
| N-07 | Low | `responseHeaders` của mock cho đặt `Set-Cookie` trên host chung (báo cáo chỉ thử biến thể CRLF) | `service/ApiMockService.java:228-230` |

| N-08 | **High (chức năng + phiên)** | Nút Logout gửi `POST /logout` → 405, phiên **vẫn còn hiệu lực**. Báo cáo nói POST hoạt động → production có thể khác `coding` | `config/SecurityConfig.java:39`, `templates/fragments/header.html:139` |

### 1.4 Kiểm chứng local (2026-11-25)

Build `17404a7`, DB H2 in-memory, chỉ nghe 127.0.0.1, dữ liệu giả.

| Mã | Kết quả chạy thật |
|---|---|
| R-01 | Tái hiện: Origin lạ được vang lại kèm credentials ở `/api/logs`, preflight DELETE và `/ws`; handshake WebSocket từ Origin lạ thành công |
| R-02 | Tái hiện: tạo config, đổi MCP token không cần token CSRF (cả khi Origin lạ). Chưa thử cross-site bằng trình duyệt |
| R-03 | Tái hiện: secret còn nguyên trong header, curl và query qua REST và `/view`. Excel: chỉ xác nhận bằng source |
| R-04 | Tái hiện: anonymous đọc được, 200/500 và hai thông điệp 404 phân biệt username, `/generate` chạy được, file bị cũ |
| R-05 | Production: HTTP phục vụ 200, không redirect; `Location` http; không HSTS. Tái hiện ở app: `Location` http, không HSTS. Với `forward-headers-strategy=native`: `Location` https, cookie `Secure`, có HSTS. Phần proxy: chưa kiểm |
| R-06 | Tái hiện: `sourceIp` theo XFF giả; không có XFF thì `null` |
| R-07 | Tái hiện 500 (anonymous, `sort` lạ, `/view?size=0`, `page=-1`, `length=0`, id không tồn tại). `size=100000` ở `/api/logs` bị kẹp 2000 |
| R-08 | Tái hiện: 30 lần login sai, 0 lần 429; `admin`/`admin123` đăng nhập được trên DB mới |
| R-09 | Tái hiện phần header; SRI xác nhận bằng source |
| R-10 | Tái hiện: `123456` được nhận, GET `/logout` huỷ phiên. Header tên instance không có ở app |
| Mass assignment | Không tái hiện: field chủ sở hữu bị bỏ qua |
| DELETE logs | Chủ: 200 và xoá hết; anonymous: 500 |
| STOMP | Tái hiện: user khác nhận được thông báo |
| N-01 | **Tái hiện**: user B đọc log và secret của user A (200); `/api/logs` cùng tình huống trả 403 |
| N-02 | **Tái hiện trong Chromium**: script của mock đọc được trang cùng origin. `sandbox` chặn script; `sandbox allow-scripts` vẫn đọc được vì CORS hiện tại chấp nhận `Origin: null` |
| N-03 | **Production đang mở** (GET thụ động 2026-11-25 14:07): trang login console hiện ra, không bị chặn remote; không thử đăng nhập. **Tái hiện** local: trang console mở được khi gọi từ localhost. Bật `native` thì XFF công khai bị chặn, còn XFF giả `127.0.0.1` qua proxy tin cậy **mở được** → bước 2 phải xong trước bước 4 |
| N-04 → N-08 | Tái hiện cả năm (`delayMs=999999` lưu được; curl còn nguyên dấu `'`; `confirmPassword` khác vẫn đổi; `Set-Cookie: JSESSIONID` lọt; POST `/logout` 405). Chưa đo cạn thread |

## 2. Approach và quyết định

- **Thứ tự:** lộ dữ liệu trực tiếp trước (N-01, N-03, N-02), rồi nền proxy (R-05/R-06), rồi CORS + CSRF, rồi phần còn lại. Đề xuất "một lần deploy" R-01+R-02+R-05 được giữ: mỗi bước một commit, deploy chung.
- **Không bật forward headers trước khi tắt H2 console** (N-03) và trước khi biết proxy có ghi đè header IP hay không.
- **R-03:** dùng lại `McpRedactor.isSensitiveKey` ở lúc ghi, thay giá trị bằng `***`. Không dùng whitelist header như báo cáo: sản phẩm là công cụ debug webhook, whitelist làm mất header chữ ký và header tuỳ biến. Giữ lớp che ở MCP cho dữ liệu cũ.
- **N-02:** thêm `Content-Security-Policy: sandbox` (không `allow-scripts`) cho response `/api/@*/**` (trình duyệt coi là origin riêng; client API không bị ảnh hưởng). Tách domain riêng tốt hơn nhưng đổi URL của mọi người dùng → loại ở giai đoạn này.
- **CORS:** bỏ mapping `/**`; chỉ giữ `/api/@*/**` và `/mcp/**`, không credentials. Pattern `/api/@*/**` không khớp `/api/logs/**` và `/api/configs/**`.
- **Không thêm thư viện.** Test bằng `@SpringBootTest(RANDOM_PORT)` + `TestRestTemplate` với H2 in-memory (repo không có `spring-security-test`). Rate limit dùng lại `McpRateLimiter`.
- **Không đổi schema.** Rollback mặc định của mỗi bước: revert commit của bước đó và deploy lại.

### Chi tiết từng bước

**Bước 1 — N-01: kiểm tra chủ ở `/view/@{username}`.**
Sửa `WebhookViewController` (chặn khi khác chủ, trả 403). Admin vẫn xem qua `/admin/user/@{u}/logs`. Test: chủ 200, user khác 403, admin route 200. Tác động phụ: link `/view/@người-khác` hết dùng được, kể cả với admin.

**Bước 2 — N-03: tắt H2 console.**
`application.properties` `spring.h2.console.enabled=${SPRING_H2_CONSOLE_ENABLED:false}`; bỏ `/h2-console/**` khỏi permitAll, chỉ ADMIN khi bật. Cập nhật README, SECURITY, DATABASE_MIGRATION. Test: anonymous không vào được. Tác động phụ: ai đang dùng console phải bật lại bằng biến môi trường. Rollback: đặt biến `true`. Đổi mật khẩu DB và admin: xem bước 14.

**Bước 3 — N-02, N-07: cô lập nội dung mock.**
Filter (hoặc chèn ở `SecurityConfig`) thêm `Content-Security-Policy: sandbox` cho `/api/@*/**`; bỏ `Set-Cookie` trong `ApiMockService.buildResponse`. Test: response HTML mock có header; dashboard không có; mock JSON giữ nguyên; `Set-Cookie` không lọt. Tác động phụ: trang HTML mock mở trong trình duyệt không chạy script/form; mock mô phỏng `Set-Cookie` hết tác dụng (cần chốt, mục 6).

**Bước 4 — R-05, R-06: proxy headers, HTTPS, IP thật.**
`application.properties`: `server.forward-headers-strategy=native`, tên header IP cấu hình qua biến môi trường, `server.servlet.session.cookie.secure` (biến môi trường, bật ở production), `same-site=lax`, `http-only`. `RequestLogService`, `FailureSimulationService`: dùng `request.getRemoteAddr()`. `docker-compose.yml`, README. Test: XFF giả từ client không tin cậy không đổi `sourceIp`; proto https → `Location` https, có HSTS. Tác động phụ: `{{remoteAddr}}`, `{{scheme}}`, `{{url}}` trong template đổi theo client thật; chạy HTTP thuần phải tắt `secure`. Rollback: biến môi trường. **Phụ thuộc:** câu hỏi 2; chạy sau bước 2. `includeSubDomains`/`preload` không bật thêm.

**Bước 5 — R-01: CORS theo allow-list.**
`WebConfig` như mục 2 (thêm PATCH, HEAD cho mock); `WebSocketConfig` chỉ nhận origin của chính host (domain trong Settings). Test: Origin lạ tới `/api/logs`, `/dashboard` không có `Access-Control-Allow-Origin`; mock vẫn có CORS, không credentials; `/mcp` giữ kiểm tra Origin riêng. Tác động phụ: frontend gọi mock bằng `credentials: 'include'` sẽ lỗi; WebSocket sai nếu domain cấu hình sai. Nên chạy sau bước 4.

**Bước 6 — R-02, N-08, GET logout của R-10: bật CSRF, sửa logout.**
`SecurityConfig`: bật CSRF, bỏ qua **chỉ** `/api/@*/**` và `/mcp/**`; logout về POST mặc định. `AuthController`: bỏ GET `/logout`. Form `th:action` tự có token; phải sửa tay: `templates/api-config.html` (`deleteForm` dòng 302, hai `fetch` dòng 351 và 382). `admin/users.html` đã có sẵn token. Test: POST/DELETE thiếu token 403, đủ token chạy; mock và MCP POST không cần token; bấm thử mọi form; POST `/logout` huỷ phiên. Tác động phụ: form mở lâu quá phiên sẽ 403 (cần thông báo thân thiện); script gọi `/api/configs`, `/api/logs` bằng cookie phải gửi token.

**Bước 7 — R-03, N-05: che secret khi ghi log, sửa curl.**
`RequestLogService`: che header nhạy cảm và query param nhạy cảm (cột `queryParams` và URL trong curl), escape `'`. Render template cho `responseBody` trong log dùng giá trị đã che; response gửi về caller giữ nguyên. Test: gửi `Authorization`, `Cookie`, `X-Api-Key`; không thấy giá trị qua REST, trang view, Excel, MCP; header thường còn nguyên. Tác động phụ: curl copy không chạy lại được với credential. Request body không che (chốt ở mục 6). Dữ liệu cũ: bước 14.

**Bước 8 — N-04: validate khi restore.**
`ApiConfigService.restoreApiConfigs`: validate cả danh sách bằng `Validator` trước khi lưu, `@Transactional`; `ApiConfigController`: lỗi 400. Trong `ApiMockService`: kẹp delay tối đa 60 giây để che dữ liệu cũ. Test: file sai không lưu bản ghi nào. Tác động phụ: backup cũ có giá trị sai bị từ chối. Thread mỗi request vẫn còn; đổi sang scheduler là việc riêng.

**Bước 9 — R-04: bảo vệ Swagger theo user.**
`SecurityConfig`: `/swagger/@*/**` cần đăng nhập; `SwaggerUiController`: chỉ chủ (hoặc theo câu hỏi 4). Bỏ ghi/đọc file, gọi thẳng `generateSwaggerSpec`; giữ `/generate` là redirect. Test: anonymous về login, user khác 403, chủ 200 và thấy config mới. Tác động phụ: link Swagger chia sẻ công khai hết dùng được. Oracle username ở `/api/@{u}` và `/register`: gộp thông điệp 404 của mock; register chấp nhận.

**Bước 10 — R-07: lỗi và phân trang.**
Anonymous vào `/api/logs/**`, `/api/configs/**` → 401 (rule trong `SecurityConfig`, entry point riêng cho hai path). "User not found" và config không tồn tại/khác chủ → 404 (giữ kiểu `RuntimeException` để các chỗ `catch` hiện có vẫn chạy). Whitelist `sort` (`id,timestamp,method,path,responseStatus`) → 400. Kẹp `size`/`page`/`length` ở view, admin, configs (1–200). Test từng nhánh. Tác động phụ: client đang dựa vào 500 sẽ thấy 401/404.

**Bước 11 — R-08: giới hạn login/register.**
Dùng `McpRateLimiter` theo IP và theo IP+username cho POST `/login`, theo IP cho POST `/register`; trả 429 + `Retry-After`. Không khoá tài khoản (tránh bị lợi dụng khoá người khác). Đề xuất: 10 lần/phút/IP+username, 30/phút/IP, register 5/phút/IP. Test: vượt ngưỡng 429. Tác động phụ: người dùng chung NAT. **Phụ thuộc bước 4** (IP thật). CAPTCHA và xác minh email: ngoài phạm vi.

**Bước 12 — R-10, N-06: mật khẩu và đổi mật khẩu.**
Min 8 ở ba DTO và gợi ý trên form, chặn danh sách mật khẩu phổ biến ngắn, so `confirmPassword`. Test biên. Tác động phụ: mật khẩu cũ vẫn đăng nhập được; chỉ áp dụng khi đặt mới.

**Bước 13 — R-09: SRI và header trình duyệt.**
Pin phiên bản + `integrity`/`crossorigin` cho tài nguyên CDN; logo dùng `static/images/logo-webhook.png`. Thêm `Referrer-Policy`, `Permissions-Policy`, CSP ở chế độ **Report-Only** (15 template còn inline; siết là việc riêng). Test: trang không lỗi console; hash khớp. Tác động phụ: nâng phiên bản CDN phải đổi hash.

**Bước 14 — Vận hành (người có quyền hạ tầng/DBA, ngoài repo).**
Proxy: redirect 80→443, xoá header IP do client gửi rồi ghi lại, bỏ header tên instance và cookie rác, chặn `/h2-console`. Đổi mật khẩu admin mặc định và DB. Xoá tài khoản `PENTEST-*` (kéo theo config, token; kiểm tra log). Quyết định xoá log cũ chứa credential. Kiểm quyền ghi của bucket logo. Rollback: theo cấu hình proxy đã lưu trước khi đổi; dữ liệu cần backup trước.

**Bước 15 — Nghiệm thu và tài liệu.**
Chạy toàn bộ test, retest theo báo cáo (local; production theo câu hỏi 7), cập nhật `SECURITY.md` "Known limitations", README, CHANGELOG. STOMP: chặn subscribe topic người khác bằng interceptor (admin được phép).

## 3. Tiến độ

| # | Bước | Trạng thái | Bắt đầu | Kết thúc | Delta (phút) | Ghi chú |
|---|---|---|---|---|---|---|
| 0 | Kiểm chứng local | xong | 2026-11-25 13:13 | 2026-11-25 13:18 | 5 | ước lượng, chưa xác nhận |
| 1 | N-01 chủ sở hữu `/view` | xong | 2026-11-25 13:30 | 2026-11-25 13:33 | 3 | ước lượng 1.5; đã commit, PR #54 |
| 2 | N-03 tắt H2 console | xong | 2026-11-25 13:33 | 2026-11-25 13:36 | 3 | 1.5; đã commit, PR #54 |
| 3 | N-02, N-07 cô lập mock | xong | 2026-11-25 13:54 | 2026-11-25 13:58 | 4 | ước lượng 3; commit `2f24559` |
| 3 | (tiếp) | xong | 2026-11-25 14:07 | 2026-11-25 14:11 | 4 | chặn `Clear-Site-Data` |
| 4 | R-05, R-06 proxy headers, cookie, IP | xong | 2026-11-25 15:32 | 2026-11-25 15:34 | 2 | ước lượng 4; commit `8e30e81` |
| 5 | R-01 CORS | xong | 2026-11-25 14:32 | 2026-11-25 14:35 | 3 | ước lượng 2.5; commit `5d1c56d` |
| 6 | R-02, N-08 CSRF, logout POST | xong | 2026-11-25 14:35 | 2026-11-25 14:38 | 3 | ước lượng 5; commit `a6ea4eb` |
| 7 | R-03, N-05 che log, curl | xong | 2026-11-25 15:50 | 2026-11-25 15:53 | 3 | ước lượng 4; commit `3f29908`, mốc chưa xác nhận |
| 8 | N-04 validate restore | xong | 2026-11-25 15:53 | 2026-11-25 15:55 | 2 | ước lượng 1.5; commit `03cfd30`, mốc chưa xác nhận |
| 9 | R-04 Swagger | xong | | | | ước lượng 2; commit `59e9c85`, mốc giờ không ghi |
| 10 | R-07 lỗi, sort, size | xong | | | | ước lượng 3; commit `dc72dac` |
| 11 | R-08 rate limit | xong | | | | ước lượng 3; commit `ce86291` |
| 12 | R-10, N-06 mật khẩu | xong | | | | ước lượng 1.5; commit `1ae720c` |
| 13 | R-09 SRI, header | xong | | | | ước lượng 3; commit `67c3e7e` |
| 14 | Vận hành ngoài repo | xong (theo xác nhận của dev) | | | | không tính giờ dev |
| 15 | STOMP, nghiệm thu, tài liệu | xong (phần repo) | | | | ước lượng 3; commits `e8aca66`, `364d383`; 173 test đạt 2026-12-02; retest production chờ câu hỏi 7 |
| **Tổng** | | | | | **32** | = 0.5h · Ước lượng: 38.5 |

Ước lượng là phán đoán theo mô hình AI làm + DEV review, vì baseline không có dòng riêng cho sửa lỗi bảo mật.

## 4. Risks và Unknowns

- **Risk:** CSRF làm hỏng form hoặc client ngoài → **Mitigation:** thử mọi form, test mock và MCP không cần token.
- **Risk:** tin header IP khi proxy không ghi đè → IP giả, vượt rate limit, mở lại H2 console → **Mitigation:** bước 2 trước, bước 14 (proxy) trước khi bật bước 4 ở production.
- **Risk:** cookie `Secure` khi HTTPS chưa ép → người dùng HTTP không đăng nhập được → **Mitigation:** bật sau khi proxy redirect.
- **Unknown:** production có khớp `coding` không → **Plan:** so commit đang chạy.
- **Unknown:** có người dùng thật và log chứa credential thật không → **Plan:** hỏi chủ sản phẩm; nếu có, N-01 và R-03 cần xét như sự cố lộ dữ liệu.

## 5. Tiêu chí hoàn thành

- [x] User A không đọc được log của B qua `/view` (bước 1; các route log khác đã chặn sẵn)
- [x] Anonymous không vào được H2 console (2)
- [x] HTML mock có CSP sandbox, không đặt được cookie (3)
- [x] HTTP → 301 HTTPS, cookie `Secure; SameSite=Lax`, có HSTS; XFF giả không đổi `sourceIp` (4, 14)
- [x] Origin lạ không nhận header CORS ở route dùng cookie (5)
- [x] Mọi POST/DELETE dùng cookie thiếu token → 403; mock và MCP vẫn chạy (6)
- [x] Secret trong header không xuất hiện ở REST, view, Excel, MCP với log mới (7)
- [x] Restore sai → 400, không lưu gì (8)
- [x] Swagger user khác/anonymous bị chặn (9)
- [x] Không còn 500 cho các input R-07; `sort` lạ → 400; anonymous → 401 (10)
- [x] Vượt ngưỡng login/register → 429 (11)
- [x] Mật khẩu yếu hoặc không khớp bị từ chối (12)
- [x] Tài nguyên CDN có SRI (13)
- [x] Tài khoản thử nghiệm đã dọn (14, ngoài repo)
- [x] Subscribe topic người khác bị chặn; `./mvnw test` đạt (15)

## 6. Câu hỏi / Phụ thuộc

1. Production đang chạy commit nào, có người dùng và log thật không?
2. Ai quản lý proxy; nó có xoá `X-Forwarded-For` do client gửi không, IP proxy nhìn từ app là mạng riêng hay công khai?
3. (Đã chốt 2026-11-25: che lúc ghi, không che body) R-03: che lúc ghi (đề xuất, mất giá trị gốc vĩnh viễn) hay chỉ lúc đọc? Có che request body không (đề xuất: không)?
4. Swagger theo user: chỉ chủ xem (đề xuất) hay cho chủ bật công khai?
5. (Đã chốt 2026-11-25: chấp nhận) N-02/N-07: chấp nhận HTML mock bị sandbox và bỏ `Set-Cookie` (đề xuất), hay làm domain riêng cho mock?
6. Log cũ chứa credential: xoá hay giữ?
7. Cho phép retest trên production sau deploy không?

## Nhật ký thay đổi plan
- 2026-11-25: kiểm chứng local, thêm mục 1.4 và N-08 — theo yêu cầu kiểm chứng. Ước lượng giữ 38.5.
- 2026-11-25: tạo Jira [QUYIT-1121](https://nhquydev.atlassian.net/browse/QUYIT-1121) (Task, To Do, Sprint 36, Tháng 11/2026, 38h30m, Relates QUYIT-162).
- 2026-11-25: duyệt bước 1–2, làm trên nhánh `feature/security-remediation`; 117 test đạt, test mới fail trên code cũ. Không dùng file giao việc (làm tuần tự, nhiều bước sửa chung `SecurityConfig`). Bước 3 trở đi chưa duyệt.
- 2026-11-25: commit `b0c9af8` (bước 1), `11c0fd3` (bước 2, kèm tài liệu cũ trong `docs/`), PR [#54](https://github.com/nguyenquy0710/Webhook-MockAPI/pull/54) vào `coding`. Bước 3 được duyệt và đã làm: 122 test đạt, thử Chromium đạt; chưa commit. Header `Clear-Site-Data` của mock chưa chặn (ngoài phạm vi đã duyệt).
- 2026-11-25: bước 3 commit `2f24559`, đã push vào PR #54, kèm chặn `Clear-Site-Data`. QUYIT-1121 sang In Progress. Kiểm chứng production thụ động: N-03 mở công khai; suy ra app thấy proxy là loopback hoặc `web-allow-others` đang bật. POST `/logout` khi chưa đăng nhập ra 302 về login giống `coding` nên không còn là bằng chứng production khác code. Bước 4 vẫn cần cấu hình proxy (XFF có bị ghi đè không).
- 2026-11-25: bước 5–6 đã làm, 131 test đạt, thử UI bằng Chromium đạt; chưa commit. Thêm `templates/error/403.html`, `/error` permitAll, `TestBrowser`.
- 2026-11-25: đã có cấu hình proxy. `X-Forwarded-For` được **nối thêm** (không ghi đè), app đọc giá trị đầu nên bị giả. Bước 4: dùng header IP mà proxy **ghi đè**; proto đã ghi đè nên tin được; port được nối thêm nên cần đổi sang ghi đè ở proxy; đoạn cấu hình nhận được không có redirect HTTPS.
- 2026-11-25: bước 5–6 đã push (PR #54). Bước 4 đã làm, 137 test đạt, chưa commit; kèm sửa tài liệu cũ về CORS/CSRF/logout trong `docs/`. Không đặt `cookie.secure` cứng: Tomcat tự thêm `Secure` khi request là HTTPS, nên không làm hỏng HTTP trước khi proxy redirect. Bỏ qua host/port header của proxy. Tiêu chí R-05 ở mục 5 còn chờ redirect HTTPS (bước 14).
- 2026-11-25: bước 4 `8e30e81`, tài liệu `cadf279`, đã push PR #54; build-test đạt, SonarCloud fail (rating), chưa merge. Bước 7–8 đã làm, 142 test đạt, chưa commit.
- 2026-11-25: theo yêu cầu "tắt h2-console cho app luôn": loại hẳn `H2ConsoleAutoConfiguration` (thay cho tắt mặc định + ADMIN của bước 2), bỏ cấu hình và rule liên quan, cập nhật tài liệu. 141 test đạt; ép bật bằng biến môi trường vẫn 404. Chưa commit. Hệ quả: hết backup online bằng console. Kiểm tra thụ động 19:28: production vẫn mở console và chưa có bản vá.
- 2026-11-25: commit `3f29908`, `03cfd30`, `eca000c` (gỡ H2 console), `b50f336`; PR #54 **đã merge** vào `coding` (người dùng đồng ý dù SonarCloud đỏ; 3 cảnh báo còn lại là chủ đích hoặc không áp dụng). Chưa deploy production.
- 2026-12-02: đối chiếu git: bước 9–13 và STOMP đã commit từ 2026-11-25 nhưng plan chưa cập nhật; chạy `./mvnw test` 173 đạt. Còn lại: bước 14 (hạ tầng/DBA), tiêu chí R-05 (redirect HTTPS ở proxy), retest production, merge nhánh `local/security-plan`.
- 2026-12-02: theo yêu cầu dev, chuyển plan sang done. Bước 14 và tiêu chí R-05 tick theo xác nhận của dev, chưa được kiểm chứng lại trên production.
