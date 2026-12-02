---
mode: pre
type: feature
status: completed
priority: medium
complexity: medium
impact: medium
related_issues: []
related_prs: [60]
estimated_hours: 6
estimated_md: 0.75
time_spent_hours: 2
time_spent_md: 0.25
completed_date: 2026-12-02
assign_tasks: false
---

# Kế hoạch: Biến ngẫu nhiên cho template Response Body

> **Ngày lập:** 2026-12-02
> **Scope dự kiến:** `RequestUtils`, một lớp mới `TemplateRandom`, form Create/Edit API Configuration (gợi ý biến, kiểm tra JSON), USER-GUIDE, test

## 1. Bối cảnh
Hiện tại Response Body chỉ dùng được biến tĩnh lấy từ request: `{{method}}`, `{{remoteAddr}}`, `{{headers.*}}`, `{{queryParams.*}}`...
Yêu cầu mới là thêm nhóm biến sinh giá trị ngẫu nhiên: số trong một khoảng, IPv4, User-Agent, một giá trị trong enum, UUID v7, và vài biến đề xuất thêm.

Những gì đọc được từ code:
- [RequestUtils.applyTemplate](../src/main/java/vn/autobot/webhook/utils/RequestUtils.java) tìm biến bằng regex `\{\{([^}]+)}}`, nên tham số của biến không được chứa ký tự `}`.
- Template được render **hai lần** cho mỗi request:
  - lần 1 ở [ApiMockService.java:261](../src/main/java/vn/autobot/webhook/service/ApiMockService.java), cho response trả về;
  - lần 2 ở [RequestLogService.java:186](../src/main/java/vn/autobot/webhook/service/RequestLogService.java), qua `MaskedRequest`, cho body lưu vào log.
  
  Lần render thứ hai cố ý dùng request đã che giá trị nhạy cảm (tính năng che dữ liệu của 1.0.12). Vì vậy không thể chỉ lưu thẳng body đã trả về vào log.
- Ô kiểm tra JSON trên form ([api-config-edit.html:321](../src/main/resources/templates/api-config-edit.html)) thay mỗi `{{...}}` bằng chữ `x`. Biến đặt không có dấu nháy (`"n": {{...}}`) vì thế bị báo là JSON sai.
- JDK 17 không có sẵn UUID v7, và không được thêm thư viện mới.

## 2. Approach và quyết định đã chốt
**Cú pháp** (đã chốt 2026-12-02: ngoặc tròn; làm toàn bộ biến đề xuất thêm)
- Tham số đặt trong ngoặc tròn, phân tách bằng `;`, để regex hiện tại vẫn khớp:
  - `{{random.number(1;100)}}`
  - `{{random.enum(PENDING;PAID;FAILED)}}`
  - `{{random.ipv4}}`, `{{random.userAgent}}`, `{{random.uuid7}}`
- Biến đề xuất thêm:
  - `{{random.uuid}}` (UUID v4), `{{random.boolean}}`
  - `{{random.float(x;y;n)}}`: số thực từ x đến y, n chữ số thập phân
  - `{{random.string(n)}}` (chữ và số), `{{random.hex(n)}}`
  - `{{random.email}}`, `{{random.ipv6}}`
  - `{{now.iso}}`, `{{now.epoch}}`, `{{now.epochMs}}`

**Body trong log phải trùng response trả về**
- Lần render đầu tạo một "seed" ngẫu nhiên và một mốc thời gian, rồi lưu cả hai vào request attribute.
- `MaskedRequest` chuyển tiếp attribute, nên lần render cho log đọc lại đúng seed và mốc đó. Vì sinh từ cùng seed theo cùng thứ tự biến, hai lần render ra cùng giá trị.
- Cách này giữ nguyên việc che dữ liệu nhạy cảm trong log.
- Phương án đã loại: lưu thẳng body đã trả về vào log, vì sẽ lộ header nhạy cảm được echo lại trong response.

**Kiểu giá trị trong JSON**
- Biến được thay như chuỗi thô: `"n": {{random.number(1;10)}}` cho ra số, còn `"n": "{{random.number(1;10)}}"` cho ra chuỗi.
- Đổi ô kiểm tra JSON trên form để thay biến bằng `0` thay cho `x`, nhờ vậy cả hai cách viết đều hợp lệ.
- *Đã chốt với người dùng 2026-12-02.*

**Tham số sai** (x > y, không phải số, enum rỗng, tên biến random không có): giữ nguyên chuỗi biến gốc, giống cách xử lý lỗi hiện có.

**Phạm vi**
- Các bộ sinh giá trị đặt trong lớp mới `utils/TemplateRandom`. `applyTemplate` chỉ chuyển sang lớp này các biến bắt đầu bằng `random.` hoặc `now.`.
- Biến tĩnh giữ nguyên hành vi.
- Danh sách User-Agent đặt cứng trong code, khoảng 10 UA phổ biến.

## 3. Tiến độ
| # | Bước | Trạng thái | Bắt đầu | Kết thúc | Delta (phút) | Ghi chú |
|---|---|---|---|---|---|---|
| 0 | Phân tích và lập plan | xong | 2026-12-02 15:48 | 2026-12-02 17:17 | 89 | gồm thời gian chờ chốt; kết thúc khi tạo nhánh |
| 1 | Tạo nhánh `feature/random-template-variables` từ `coding` (pull trước) | xong | 2026-12-02 17:17 | 2026-12-02 17:17 | 0 | |
| 2 | `TemplateRandom` (bộ sinh giá trị, seed, mốc thời gian theo request) + nối vào `applyTemplate` | xong | 2026-12-02 17:17 | 2026-12-02 17:24 | 7 | bước 2–7 làm liền một lượt, mốc chung |
| 3 | Unit test cho từng biến | xong | | | | `TemplateRandomTest` (7 test) |
| 4 | Test tích hợp: log trùng response | xong | | | | `RandomTemplateLogTest`, có cả delay 50 ms và header bị che |
| 5 | Form: ô kiểm tra JSON thay `x` bằng `0`; bảng biến trong `fragments/request-vars.html` | xong | | | | |
| 6 | Cập nhật `docs/USER-GUIDE.md` | xong | | | | |
| 7 | `./mvnw test` toàn bộ | xong | | | | 173 test, 0 lỗi |
| 8 | Bàn giao: commit, push, MR, tracker | xong | 2026-12-02 17:24 | 2026-12-02 17:52 | 28 | commit 88cbea7, PR #60 |
| 8 | (tiếp) sửa 2 code smell SonarCloud, commit, push | xong | | 2026-12-02 19:17 | | commit c5c6801; chưa có mốc bắt đầu, chờ xác nhận thời lượng |
| **Tổng** | | | | | **124** | = 2h (0.25 MD), chưa gồm dòng 8 (tiếp) · Ước lượng: 6h (0.75 MD) |

## 4. Risks và Unknowns
- **Risk:** Lần render cho log có thứ tự biến khác lần đầu, khiến giá trị bị lệch. → **Mitigation:** cả hai lần dùng cùng template và cùng hàm, nên thứ tự giống nhau; có test ở bước 4.
- **Risk:** Response có delay (tối đa 60 s) làm biến `now.*` lệch giữa hai lần render. → **Mitigation:** mốc thời gian lưu trong request attribute ngay từ lần render đầu.
- **Risk:** Giá trị enum chứa `;`, `)` hoặc `}` không dùng được. → **Mitigation:** ghi rõ là hạn chế trong USER-GUIDE.
- **Unknown:** Response bị lỗi giả lập (failure simulation) vẫn lưu body cấu hình vào log, như hiện tại. Plan này giữ nguyên hành vi đó.

## 5. Tiêu chí hoàn thành
- Mọi biến trong mục 2 sinh đúng định dạng và nằm trong khoảng; tham số sai thì giữ nguyên chuỗi biến.
- Body trong log trùng response trả về khi có biến random. Header nhạy cảm echo trong body vẫn bị che trong log.
- Biến tĩnh không đổi hành vi; test hiện có pass; `./mvnw test` pass toàn bộ.
- Form chấp nhận biến đặt không có dấu nháy; bảng gợi ý biến và USER-GUIDE có biến mới.
- Không thêm dependency, không đổi schema DB.

## Kết quả
- **Đã làm:**
  - Thêm biến `random.*` (number, float, enum, boolean, uuid, uuid7, ipv4, ipv6, userAgent, string, hex, email) và `now.*` (iso, epoch, epochMs) trong [TemplateRandom.java](../src/main/java/vn/autobot/webhook/utils/TemplateRandom.java), nối vào `RequestUtils.applyTemplate`.
  - Seed và mốc thời gian lưu trong request attribute, nên body trong log trùng response mà vẫn che header nhạy cảm.
- **Form và tài liệu:** form Edit chấp nhận biến không có dấu nháy (ô kiểm tra JSON thay biến bằng `0`); bảng biến trong `fragments/request-vars.html` và `docs/USER-GUIDE.md` đã cập nhật.
- **Test:** `TemplateRandomTest` (7 test) và `RandomTemplateLogTest` (qua HTTP, có delay, có header bị che); 173 test pass; CI `build-test` và SonarCloud pass, 0 issue.
- **Commit và merge:** 88cbea7, c5c6801; PR #60 đã merge vào `coding` (44e554f).
- **Sau review SonarCloud:**
  - bỏ `Thread.sleep` trong test, thay bằng `@SpyBean` + `BlockingQueue`;
  - kiểm tra `NaN` tường minh.
- **Việc còn mở:**
  - chưa kiểm tra bảng biến mới trên trình duyệt;
  - prototype `docs/prototype/` chưa cập nhật;
  - chưa có issue Jira.
- **Hạn chế:**
  - giá trị enum không chứa được `;`, `)`, `}`;
  - response lỗi giả lập vẫn lưu body cấu hình vào log (giữ hành vi cũ).

## 6. Câu hỏi / Phụ thuộc
Đã chốt với người dùng 2026-12-02:
- Cú pháp ngoặc tròn: `{{random.number(1;100)}}`.
- Thay như chuỗi thô: không có dấu nháy thì ra số, có dấu nháy thì ra chuỗi.
- Làm toàn bộ biến đề xuất thêm: uuid, boolean, float, string, hex, email, ipv6, now.*.
- File plan giữ ở local (`.git/info/exclude`), không commit.
