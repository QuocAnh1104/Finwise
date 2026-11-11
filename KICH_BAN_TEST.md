# Kịch bản kiểm thử Finwise (theo vai người dùng)

> Tài liệu hướng dẫn kiểm thử thủ công toàn bộ hệ thống **Finwise** (frontend `finwise-frontend` + backend `finwise-backend`)
> với Plaid Sandbox và trợ lý AI thật. Mỗi kịch bản ghi: **làm gì → trên màn nào → bấm gì → kết quả mong đợi**.
> Cột cuối của bảng tổng hợp (mục 12) dùng để đánh dấu Đạt / Không đạt.

## Mục lục

0. [Chuẩn bị môi trường](#0-chuẩn-bị-môi-trường)
1. [Người dùng làm được gì trên hệ thống](#1-người-dùng-làm-được-gì-trên-hệ-thống)
2. [Tài khoản, đăng nhập và bảo mật](#2-tài-khoản-đăng-nhập-và-bảo-mật)
3. [Liên kết ngân hàng và tài khoản](#3-liên-kết-ngân-hàng-và-tài-khoản)
4. [Giao dịch](#4-giao-dịch)
5. [Tổng quan, phân tích và báo cáo](#5-tổng-quan-phân-tích-và-báo-cáo)
6. [Quản lý nợ](#6-quản-lý-nợ)
7. [Thông báo, cài đặt cảnh báo và dự báo](#7-thông-báo-cài-đặt-cảnh-báo-và-dự-báo)
8. [Trợ lý AI](#8-trợ-lý-ai)
9. [Hồ sơ, cài đặt chung, xóa tài khoản](#9-hồ-sơ-cài-đặt-chung-xóa-tài-khoản)
10. [Quản trị viên (Admin)](#10-quản-trị-viên-admin)
11. [Phân quyền và phiên đăng nhập](#11-phân-quyền-và-phiên-đăng-nhập)
12. [Bảng tổng hợp kết quả](#12-bảng-tổng-hợp-kết-quả)

---

## 0. Chuẩn bị môi trường

### 0.1 Chạy hệ thống

| Bước | Lệnh / thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Cửa sổ PowerShell 1: `cd "C:\Users\Quoc Anh\Desktop\ky1nam4\Fin_smart\finwise-backend"` → `.\mvnw.cmd spring-boot:run` (máy cần cài **JDK 21**) | Log có dòng `Started FinwiseApplication` và `Đã tạo người dùng mẫu minhanh@gmail.com` (lần chạy đầu) |
| 2 | Cửa sổ PowerShell 2: `cd "C:\Users\Quoc Anh\Desktop\ky1nam4\Fin_smart\finwise-frontend\frontend"` → `npm run dev` | Log Vite: `Local: http://localhost:5173/` |
| 3 | Mở trình duyệt (Chrome / Edge) vào `http://localhost:5173` | Hiện trang giới thiệu (Landing) của Finwise |
| 4 | (Tùy chọn) Mở `http://localhost:8080/api/v1/health` | JSON `"status":"ok"`, các mục `database`, `plaid`, `llm`, `vectorStore` đều `ok` |

**Làm lại dữ liệu từ đầu:** tắt backend, xóa thư mục `finwise-backend\data` và `finwise-backend\storage`, chạy lại bước 1.

### 0.2 Tài khoản dùng để test

| Vai trò | Email | Mật khẩu | Ghi chú |
|---|---|---|---|
| Người dùng mẫu | `minhanh@gmail.com` | `Finwise@2026` | Đã liên kết **First Platypus Bank** (Plaid Sandbox), có 2 khoản nợ nhập tay, ngân sách, thông báo |
| Quản trị viên | `admin@finwise.app` | `Admin@2026` | Vào khu Admin |
| Người dùng test (email thật) | `<gmail-của-bạn>+test1@gmail.com` (tự đăng ký ở A01) | `Finwise@2026` | Email gửi về **hộp thư Gmail của bạn** (xem mục 0.3). Dùng cho **mọi** kịch bản có gửi email |
| Người dùng test thứ hai | `<gmail-của-bạn>+test2@gmail.com` | `Finwise@2026` | Dùng cho kịch bản bị xóa / bị khóa (H03, I02) để giữ lại tài khoản test1 |

> ⚠️ **Không** thực hiện các thao tác có gửi email (Quên mật khẩu, 2FA qua email, cảnh báo qua email) trên tài khoản mẫu
> `minhanh@gmail.com`: hệ thống gửi thư **thật**, và địa chỉ đó có thể thuộc về người khác. Mọi kịch bản email dùng tài khoản test ở trên.

**Thông tin đăng nhập ngân hàng trong cửa sổ Plaid (Sandbox):**

| Tên đăng nhập | Mật khẩu | Dữ liệu |
|---|---|---|
| `user_good` | `pass_good` | Ít giao dịch, nhiều loại tài khoản |
| `user_transactions_dynamic` | bất kỳ | Khoảng 90 ngày giao dịch, có giao dịch định kỳ |

### 0.3 Email thật (Gmail)

Backend đã cấu hình gửi thư qua Gmail (file `finwise-backend\.env`, các biến `SMTP_*`). Mọi email được gửi **thật** tới địa chỉ người dùng
đã đăng ký, người gửi là **Finwise** (địa chỉ Gmail đã cấu hình).

| Email | Tiêu đề | Nội dung | Hiệu lực |
|---|---|---|---|
| Xác thực tài khoản | **Xác thực tài khoản Finwise** | Link `http://localhost:5173/verify-email?token=...` | 24 giờ, mỗi link dùng một lần; gửi lại **không** làm hỏng link cũ |
| Đặt lại mật khẩu | **Đặt lại mật khẩu Finwise** | Link `http://localhost:5173/reset-password?token=...` | 30 phút, dùng một lần; yêu cầu link mới thì **link cũ hết hiệu lực** |
| Mã 2FA qua email | **Mã xác thực Finwise** | Mã 6 số | 5 phút |
| Cảnh báo (nếu bật "Thông báo qua email") | Tiêu đề của cảnh báo, ví dụ "Số dư thấp: …" | Nội dung cảnh báo + link **Mở Finwise** | — |

**Mẹo dùng một Gmail cho nhiều tài khoản test:** Gmail bỏ qua phần sau dấu `+`. Ví dụ Gmail của bạn là `tenban@gmail.com`,
thì `tenban+test1@gmail.com`, `tenban+test2@gmail.com`… đều về cùng hộp thư `tenban@gmail.com`, nhưng Finwise coi là các tài khoản khác nhau.

**Lưu ý:**

- Thư thường đến trong vài giây. Không thấy thì xem thư mục **Spam / Thư rác** (bấm "Không phải thư rác" để các thư sau vào Hộp thư đến).
- Link trong email trỏ về `http://localhost:5173`, nên **mở trên chính máy đang chạy Finwise** (frontend phải đang chạy).
- Nếu email không tới, cửa sổ backend có dòng `Gửi email thất bại: …` (thường do sai mật khẩu ứng dụng Gmail).
- Nếu xóa cấu hình `SMTP_*` khỏi `.env`, backend quay về chế độ in email ra log (dòng `[DEV MAIL]`); khi đó lấy link / mã trong cửa sổ backend.

### 0.4 Lưu ý về dữ liệu

- Ngân hàng là **ngân hàng Mỹ giả lập của Plaid**, số tiền USD được quy đổi sang VND (1 USD = 25.000 đ). Vì vậy số tiền khá lớn và tên cửa hàng bằng tiếng Anh (Amazon, Spotify…). Đây là dữ liệu đúng của Plaid, không phải lỗi.
- Các số liệu cụ thể (tổng chi, số giao dịch…) có thể khác nhau giữa các lần chạy. Kịch bản kiểm tra **tính nhất quán** (cùng một con số hiện giống nhau ở nhiều màn). Những chỗ có giá trị cố định thì ghi rõ con số.
- Một số dòng gợi ý trên giao diện như "Dùng mã demo 123456" hay "Mở liên kết xác thực (demo)" chỉ dùng cho chế độ dữ liệu giả của frontend. Khi chạy với backend thật, hãy dùng mã / link thật ở mục 0.3.

---

## 1. Người dùng làm được gì trên hệ thống

| Nhóm | Người dùng có thể | Màn hình chính |
|---|---|---|
| Tài khoản | Đăng ký, xác thực email, đăng nhập (kèm xác thực 2 lớp), quên / đặt lại mật khẩu, đăng xuất | Đăng ký, Đăng nhập, Xác thực 2 lớp, Quên mật khẩu |
| Ngân hàng | Kết nối ngân hàng qua Plaid, xem số dư từng tài khoản, làm mới số dư, xem biểu đồ biến động, kết nối lại, ngắt kết nối | Tài khoản, Kết nối ngân hàng, Chi tiết tài khoản |
| Giao dịch | Xem / tìm / lọc giao dịch, đổi danh mục, ghi chú, xem khoản định kỳ, xem theo danh mục, xuất CSV, hỏi AI về một giao dịch | Giao dịch, Chi tiết giao dịch |
| Phân tích | Xem tổng quan tài chính, chi tiêu / thu nhập / dòng tiền theo kỳ, so sánh kỳ trước, xuất báo cáo PDF / Excel | Tổng quan, Phân tích |
| Nợ | Thêm / sửa / xóa khoản nợ, ghi nhận thanh toán, tính lãi và lịch trả, so sánh Snowball / Avalanche, áp dụng chiến lược, đồng bộ nợ từ ngân hàng, xem tài sản ròng và DTI | Quản lý nợ, Thêm khoản nợ, Chi tiết khoản nợ, Tính lãi, Chiến lược trả nợ |
| Cảnh báo | Nhận cảnh báo ngân sách, giao dịch bất thường, số dư thấp, nhắc trả nợ; đặt ngưỡng; đánh dấu đã đọc; xem dự báo chi tiêu tháng tới | Cảnh báo, Cài đặt cảnh báo, Dự báo |
| Trợ lý AI | Hỏi bằng tiếng Việt về số dư, chi tiêu, ngân sách, tiết kiệm, nợ, kiến thức tài chính; xem nguồn; đánh giá câu trả lời; quản lý lịch sử hội thoại | Trợ lý AI, chat nổi |
| Cá nhân | Sửa hồ sơ, đổi ảnh đại diện, đổi mật khẩu, bật / tắt 2FA, quản lý phiên đăng nhập, cài đặt giao diện / thông báo, xóa tài khoản | Hồ sơ, Bảo mật, Cài đặt, Xóa tài khoản |
| Quản trị | Xem thống kê hệ thống, quản lý người dùng, quản lý kho tri thức RAG, cấu hình chatbot, xem nhật ký | Khu Admin |

---

## 2. Tài khoản, đăng nhập và bảo mật

### A01 — Đăng ký tài khoản mới

**Màn:** Landing → **Đăng ký** (`/register`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Nhập Họ và tên `Người Dùng Thử`, Email `abc` | Dưới ô email hiện "Email chưa đúng định dạng" |
| 2 | Nhập mật khẩu `abc123` | Hiện yêu cầu "Tối thiểu 8 ký tự, gồm chữ hoa, số và ký tự đặc biệt.", nút **Tạo tài khoản** chưa bấm được |
| 3 | Nhập Xác nhận mật khẩu khác mật khẩu | Hiện "Mật khẩu xác nhận chưa khớp" |
| 4 | Sửa lại: email `<gmail-của-bạn>+test1@gmail.com`, mật khẩu `Finwise@2026` (2 lần), tick "Tôi đồng ý với Điều khoản sử dụng và Chính sách bảo mật" | Nút **Tạo tài khoản** bấm được |
| 5 | Bấm **Tạo tài khoản** | Chuyển sang màn **Đăng nhập** với thông báo "Hãy kiểm tra email để xác thực tài khoản." |
| 6 | Mở hộp thư Gmail của bạn | Trong vài giây có thư **"Xác thực tài khoản Finwise"** gửi tới `…+test1@gmail.com`, nội dung "Chào Người Dùng Thử, Bấm vào liên kết dưới đây để xác thực email (hạn 24 giờ)" và một link |
| 7 | Đăng ký lại cùng email `<gmail-của-bạn>+test1@gmail.com` | Báo "Email này đã được đăng ký"; **không** có thêm thư nào được gửi |

### A02 — Xác thực email

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Trước khi xác thực, đăng nhập bằng `…+test1@gmail.com` / `Finwise@2026` | Báo "Email chưa được xác thực. Vui lòng kiểm tra hộp thư của bạn." và có nút **Gửi lại email xác thực** |
| 2 | Bấm **Gửi lại email xác thực** | Báo "Nếu email này đang chờ xác thực, bạn sẽ nhận được liên kết mới."; hộp thư có **thư thứ hai** "Xác thực tài khoản Finwise" |
| 3 | Mở thư **cũ** (thư đầu tiên), bấm link | Màn **Xác thực email** hiện "Email đã được xác thực. Bạn có thể đăng nhập." (link cũ vẫn dùng được trong 24 giờ) |
| 4 | Bấm link ở thư **thứ hai** | Báo "Liên kết không hợp lệ hoặc đã hết hạn…" vì tài khoản đã xác thực xong ở bước 3 |
| 5 | Bấm lại link ở thư đầu tiên lần nữa | Báo "Liên kết không hợp lệ hoặc đã hết hạn…" (mỗi link chỉ dùng một lần) |
| 6 | Bấm **Gửi lại email xác thực** 4 lần liên tiếp cho cùng email | Từ lần thứ 4 báo "Bạn đã yêu cầu quá nhiều lần…" (giới hạn 3 lần / giờ / email) |
| 7 | Đăng nhập bằng tài khoản vừa xác thực | Vào **Tổng quan**, hiện trạng thái rỗng "Hãy kết nối tài khoản ngân hàng để bắt đầu" / "Bắt đầu với Finwise" kèm nút **Kết nối ngân hàng ngay** |

> Bước 6 làm với một email chưa xác thực khác (ví dụ đăng ký `…+test3@gmail.com` và không xác thực), vì email đã xác thực sẽ không nhận thư nữa.

### A03 — Đăng nhập / đăng xuất

**Màn:** **Đăng nhập** (`/login`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Email `minhanh@gmail.com`, mật khẩu sai | Banner đỏ "Email hoặc mật khẩu không đúng. Vui lòng thử lại." (không nói rõ sai email hay sai mật khẩu) |
| 2 | Nhập sai liên tục 10 lần | Lần thứ 11 báo "Bạn thử quá nhiều lần, vui lòng thử lại sau ít phút." |
| 3 | Đăng nhập đúng `minhanh@gmail.com` / `Finwise@2026` | Vào **Tổng quan**, lời chào "Chào buổi …, Minh Anh" |
| 4 | Nhấn F5 tải lại trang | Vẫn đăng nhập, không bị đưa về màn Đăng nhập (phiên được làm mới tự động bằng cookie) |
| 5 | Góc phải → menu tên **Minh Anh** → **Đăng xuất** (hoặc **Cài đặt → Đăng xuất**) | Về màn Đăng nhập; vào lại `/dashboard` thì bị đưa về Đăng nhập |
| 6 | Đăng nhập bằng `admin@finwise.app` / `Admin@2026` | Vào khu **Admin** (`/admin`), có nhãn "Admin" cạnh logo |

### A04 — Quên mật khẩu / đặt lại mật khẩu

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
> Dùng tài khoản `…+test1@gmail.com`, **không** dùng `minhanh@gmail.com`.

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Màn Đăng nhập → **Quên mật khẩu?** → nhập `…+test1@gmail.com` → **Gửi link đặt lại** | Hiện "Kiểm tra hộp thư của bạn"; hộp thư nhận thư **"Đặt lại mật khẩu Finwise"** (hạn 30 phút) |
| 2 | Nhập một email chưa đăng ký (ví dụ `…+khongco@gmail.com`), gửi | Vẫn hiện "Kiểm tra hộp thư của bạn" (không tiết lộ email có tồn tại hay không), nhưng **không** có thư nào được gửi |
| 3 | Gửi yêu cầu đặt lại thêm một lần cho `…+test1@gmail.com` | Hộp thư có thư "Đặt lại mật khẩu Finwise" thứ hai |
| 4 | Bấm link ở thư **cũ** | Báo "Link đặt lại mật khẩu không hợp lệ hoặc đã hết hạn." (yêu cầu mới làm link cũ hết hiệu lực) |
| 5 | Bấm link ở thư **mới nhất** | Màn **Đặt mật khẩu mới** |
| 6 | Nhập mật khẩu yếu `12345678` | Báo mật khẩu chưa đủ mạnh, không cho lưu |
| 7 | Nhập `Finwise@2027` hai lần → **Đặt lại mật khẩu** | Về Đăng nhập với "Mật khẩu đã được đặt lại thành công. Hãy đăng nhập bằng mật khẩu mới." |
| 8 | Đăng nhập bằng mật khẩu cũ / mới | Mật khẩu cũ bị từ chối, mật khẩu mới vào được; các phiên đang đăng nhập ở nơi khác bị đăng xuất |
| 9 | Bấm lại link ở bước 5 | Báo link không hợp lệ (đã dùng) |
| 10 | Gửi yêu cầu quên mật khẩu 4 lần trong 1 giờ cho cùng email | Lần thứ 4 báo "Bạn đã yêu cầu quá nhiều lần trong một giờ…" |

### A05 — Bật xác thực 2 lớp (2FA) và đăng nhập bằng 2FA

**Màn:** Menu tên người dùng → **Hồ sơ** → **Bảo mật tài khoản** (`/profile/security`)

> Đăng nhập bằng `…+test1@gmail.com` (mật khẩu hiện tại sau A04 là `Finwise@2027`).

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Bật công tắc xác thực 2 lớp, chọn phương thức **Ứng dụng xác thực** → **Bắt đầu thiết lập** | Hiện **mã QR** và mã bí mật |
| 2 | Quét QR bằng Google Authenticator / Authy, nhập mã 6 số đang hiện trong ứng dụng | Bật thành công, hiện danh sách **10 mã dự phòng** dạng `XXXX-XXXX` và nút **Tải xuống**. Lưu lại 1 mã để dùng ở bước 5 |
| 3 | Nhập mã sai thay vì mã đúng (khi thử lại) | Báo mã không đúng hoặc đã hết hạn |
| 4 | Đăng xuất → đăng nhập lại | Sau khi nhập mật khẩu đúng, chuyển sang màn **Xác thực 2 lớp** (`/2fa`) |
| 5 | Nhập mã 6 số từ ứng dụng → **Xác nhận** | Vào Tổng quan |
| 6 | Lần đăng nhập sau: bấm **Dùng mã dự phòng**, nhập mã đã lưu | Vào được; dùng lại đúng mã đó lần sau sẽ bị từ chối |
| 7 | Nhập sai mã 5 lần liên tiếp | "Nhập sai quá nhiều lần, tài khoản tạm khóa 15 phút." |
| 8 | Tắt 2FA: **Tắt xác thực 2 lớp** → nhập mật khẩu hiện tại | 2FA tắt; đăng nhập lần sau không hỏi mã |
| 9 | Bật lại, chọn phương thức **Email** → **Bắt đầu thiết lập** | Hộp thư nhận thư **"Mã xác thực Finwise"** chứa mã 6 số (hạn 5 phút) |
| 10 | Nhập mã trong thư → xác nhận | 2FA bật bằng email, hiện 10 mã dự phòng |
| 11 | Đăng xuất → đăng nhập lại | Màn **Xác thực 2 lớp** hiện "Mã gồm 6 chữ số đã được gửi đến t****@gmail.com" (email ẩn bớt); hộp thư nhận thư "Mã xác thực Finwise" mới |
| 12 | Bấm **Gửi lại mã** ngay | Chưa bấm được (đếm ngược 60 giây); sau 60 giây bấm được và có thư mã mới |
| 13 | Nhập mã của thư **cũ** (sau khi đã gửi lại) | Báo mã không đúng (chỉ mã mới nhất có hiệu lực) |
| 14 | Nhập mã mới nhất | Vào Tổng quan |
| 15 | Chờ hơn 5 phút sau khi nhận mã rồi mới nhập | Báo mã đã hết hạn; quay lại đăng nhập để nhận mã mới |

> Sau A05, tắt 2FA ở tài khoản test1 để các kịch bản sau đăng nhập nhanh hơn.

### A06 — Đổi mật khẩu và quản lý phiên đăng nhập

**Màn:** **Bảo mật tài khoản**

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Đăng nhập `minhanh@gmail.com` ở 2 trình duyệt (ví dụ Chrome và Edge) | Mục **Phiên đăng nhập đang hoạt động** liệt kê 2 phiên, có thiết bị, trình duyệt, IP; phiên đang dùng có nhãn **Phiên hiện tại** |
| 2 | Đăng xuất phiên còn lại (nút ở dòng phiên đó) | Phiên biến mất khỏi danh sách; ở trình duyệt kia, thao tác tiếp theo bị đưa về màn Đăng nhập (trong khoảng 15 giây) |
| 3 | Đổi mật khẩu: nhập sai mật khẩu hiện tại | Báo mật khẩu hiện tại không đúng |
| 4 | Đổi mật khẩu đúng (mới: `Finwise@2028`) | Đổi thành công; các phiên ở thiết bị khác bị đăng xuất |

> Sau A04 và A06, nhớ đổi mật khẩu về `Finwise@2026` hoặc reset dữ liệu (mục 0.1) để các kịch bản sau dùng đúng mật khẩu.

---

## 3. Liên kết ngân hàng và tài khoản

### B01 — Xem danh sách tài khoản

**Màn:** Thanh bên → **Tài khoản** (`/accounts`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn Tài khoản (user mẫu) | Tiêu đề "Tài khoản ngân hàng", dòng "N tài khoản đã kết nối · Cập nhật … trước". Thẻ **Tổng số dư**, mục **Phân bổ theo tài khoản** (tổng các tỷ lệ = 100%) |
| 2 | Quan sát các thẻ tài khoản | Mỗi thẻ có tên ngân hàng (First Platypus Bank), loại (Thanh toán / Tín dụng), `****1000`, **Số dư khả dụng**, nhãn "Đã đồng bộ … trước". Khoản vay **không** nằm ở đây (chúng ở **Quản lý nợ**) |
| 3 | So sánh **Tổng số dư** ở màn Tài khoản và màn **Tổng quan** | Hai con số **bằng nhau** |
| 4 | Người dùng mới (chưa kết nối) mở màn Tài khoản | "Chưa có tài khoản nào được kết nối" và nút **Kết nối ngân hàng đầu tiên** |

### B02 — Kết nối ngân hàng mới qua Plaid

**Màn:** **Tài khoản** → **Kết nối mới** (`/accounts/connect`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Bấm **Kết nối mới** | Màn "Kết nối ngân hàng mới", thanh tiến trình 3 bước (Giới thiệu → Chọn ngân hàng → Hoàn tất), các cam kết "Chỉ đọc dữ liệu…", "Mật khẩu ngân hàng không được lưu…" |
| 2 | Bấm **Bắt đầu kết nối** | Nút đổi thành "Đang mở Plaid…", rồi mở **cửa sổ Plaid** có nhãn "Sandbox mode" ở đáy |
| 3 | Trong cửa sổ Plaid: **Continue** → tìm `Tartan Bank` → chọn **Tartan Bank** (không chọn OAuth) | Hiện màn đăng nhập ngân hàng |
| 4 | Nhập `user_good` / `pass_good` → Submit → chọn tài khoản → **Continue** cho đến khi xong | Cửa sổ Plaid đóng; màn Finwise hiện "Đang đồng bộ …" kèm thanh **Tiến độ đồng bộ** |
| 5 | Chờ khoảng 10–30 giây | "Kết nối thành công!", "Đã nhập N giao dịch trong 90 ngày gần nhất.", danh sách tài khoản vừa thêm |
| 6 | Bấm **Về trang tài khoản** | Có thêm các thẻ "Tartan Bank"; **Tổng số dư** tăng tương ứng |
| 7 | Đóng cửa sổ Plaid giữa chừng (nút X) | Màn lỗi "Phiên kết nối đã kết thúc. Vui lòng thử lại.", có nút **Thử lại** |

### B03 — Không cho liên kết trùng

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Làm lại B02 với **cùng** ngân hàng Tartan Bank | Sau khi Plaid đóng, màn lỗi "Tài khoản Tartan Bank ****0000 đã được liên kết", nút **Thử lại** / **Quay lại danh sách tài khoản**. Danh sách tài khoản không bị nhân đôi |

### B04 — Chi tiết tài khoản, biểu đồ số dư, làm mới số dư

**Màn:** **Tài khoản** → bấm vào thẻ "First Platypus Bank ****1000" (`/accounts/:id`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở chi tiết | **Số dư hiện tại**, **Số dư khả dụng**, **Cập nhật lần cuối**; biểu đồ **Biến động số dư**; danh sách **Giao dịch của tài khoản này** |
| 2 | Đổi khoảng thời gian biểu đồ (7 / 30 / 90 ngày) | Biểu đồ vẽ lại theo số ngày chọn, có % thay đổi |
| 3 | Bấm **Làm mới** | Nút hiện "Đang làm mới…", sau vài giây "Cập nhật lần cuối" đổi thành "vừa xong" |
| 4 | Bấm **Chuyển tài khoản** | Danh sách các tài khoản khác, chọn một tài khoản → trang chuyển sang tài khoản đó |
| 5 | Bấm **Làm mới** hơn 6 lần trong 1 giờ cho cùng tài khoản | Lần thứ 7 báo thao tác quá nhanh (giới hạn 6 lần / giờ / tài khoản) |
| 6 | Bấm **Xem tất cả giao dịch** | Sang màn **Giao dịch**, bộ lọc ngân hàng đặt sẵn tài khoản này |

### B05 — Ngân hàng yêu cầu đăng nhập lại ("Cần kết nối lại")

Trạng thái này xảy ra khi ngân hàng hết phiên. Để giả lập, gọi API dành cho môi trường phát triển (Swagger hoặc Postman):

1. Mở `http://localhost:8080/swagger-ui.html` → **POST /api/v1/auth/login** (user mẫu) → copy `accessToken` → **Authorize**.
2. **GET /api/v1/bank-connections** → copy `id` của Tartan Bank.
3. **POST /api/v1/plaid/sandbox/reset-login** với body `{"connectionId": "<id>"}`.

| # | Thao tác trên giao diện | Kết quả mong đợi |
|---|---|---|
| 1 | Tải lại màn **Tài khoản** | Banner vàng "Tartan Bank ****0000 cần kết nối lại", thẻ tài khoản Tartan có nhãn "Cần kết nối lại", nút **Kết nối lại** |
| 2 | Vào chi tiết tài khoản Tartan → **Làm mới** | Báo ngân hàng yêu cầu đăng nhập lại |
| 3 | Mở **Cảnh báo** | Có thông báo "Cần kết nối lại Tartan Bank" |
| 4 | Bấm **Kết nối lại** → cửa sổ Plaid mở (chế độ cập nhật) → đăng nhập `user_good` / `pass_good` | "Kết nối lại thành công!"; banner vàng biến mất; thẻ trở lại "Đã đồng bộ" |

### B06 — Ngắt kết nối ngân hàng

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Màn **Tài khoản** → nút **⋮** (Tùy chọn) trên thẻ Tartan Bank → **Ngắt kết nối** | Hộp xác nhận nêu ngắt **cả các tài khoản** của ngân hàng này và giao dịch cũ được giữ lại |
| 2 | Xác nhận | Các thẻ Tartan biến mất; **Tổng số dư** giảm tương ứng |
| 3 | Vào **Giao dịch**, lọc theo thời gian cũ | Giao dịch cũ của Tartan Bank **vẫn còn** |

---

## 4. Giao dịch

**Màn:** Thanh bên → **Giao dịch** (`/transactions`), gồm 3 tab: **Tất cả**, **Theo danh mục**, **Định kỳ**

### C01 — Xem, tìm và lọc giao dịch

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở tab **Tất cả** | Giao dịch **nhóm theo ngày** (mới nhất trước), mỗi nhóm có tổng tiền của ngày. Mỗi dòng: tên merchant, danh mục · ngân hàng, số tiền (chi màu đỏ có dấu `-`, thu màu xanh có dấu `+`). Cuối bảng: "Hiển thị 1–10 trong N giao dịch" và phân trang |
| 2 | Gõ `amazon` vào ô **Tìm theo merchant, mô tả hoặc số tiền** | Chỉ còn giao dịch Amazon |
| 3 | Gõ một số tiền đang thấy trong danh sách (ví dụ `316250`) | Chỉ còn giao dịch có **đúng** số tiền đó |
| 4 | Chọn chip **Chi tiêu** / **Thu nhập** | Chỉ còn giao dịch âm / dương |
| 5 | Chọn **Mọi danh mục** → **Ăn uống** | Chỉ còn giao dịch Ăn uống |
| 6 | **Mọi thời gian** → chọn từ ngày / đến ngày | Chỉ còn giao dịch trong khoảng ngày |
| 7 | **Khoản tiền**: từ 500.000 đến 1.000.000 | Chỉ còn giao dịch có giá trị tuyệt đối trong khoảng |
| 8 | Lọc sao cho không còn kết quả (ví dụ tìm `xyzxyz`) | "Không tìm thấy giao dịch phù hợp" và nút **Xóa bộ lọc** |
| 9 | Giao dịch đang chờ ghi sổ | Có nhãn **Đang chờ** (pending) |

### C02 — Chi tiết giao dịch, đổi danh mục, ghi chú

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Bấm vào một giao dịch Amazon | Khung **Chi tiết giao dịch**: số tiền, **Ngày giờ**, **Tài khoản**, **Trạng thái** (Đã ghi nhận / Đang chờ), **Mã giao dịch**, danh mục, **Ghi chú** |
| 2 | **Đổi danh mục** → chọn **Giải trí**, **không** tick "Áp dụng cho giao dịch cùng merchant" → **Lưu danh mục** | Chỉ giao dịch này đổi sang Giải trí |
| 3 | Làm lại, **tick** "Áp dụng cho giao dịch cùng merchant" → chọn **Mua sắm** → **Lưu danh mục** | **Mọi** giao dịch Amazon đổi sang Mua sắm (kiểm tra bằng tìm `amazon`); số liệu ở tab **Theo danh mục** và màn **Phân tích** thay đổi theo |
| 4 | Nhập ghi chú "Quà sinh nhật bạn" → **Lưu ghi chú** | Ghi chú được lưu; mở lại vẫn còn; tìm `sinh nhat` (không dấu) ra giao dịch này |
| 5 | Bấm **Hỏi AI về giao dịch này** | Mở Trợ lý AI với một hội thoại mới gắn ngữ cảnh giao dịch (xem G05) |

### C03 — Xem theo danh mục và giao dịch định kỳ

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Tab **Theo danh mục** (bộ lọc loại = **Tất cả**) | Nút ngày hiển thị **"Tháng MM/YYYY"** (tháng hiện tại, không phải "Mọi thời gian"). Dòng tóm tắt "Thu nhập tháng MM/YYYY · Chi tiêu · Còn lại" (Còn lại = Thu − Chi). Bên dưới có **hai khối**: **Chi tiêu** và **Thu nhập**. Mỗi khối có dòng "Tổng … (100%)" và danh sách danh mục với số tiền, số giao dịch, tỷ lệ % có 1 chữ số thập phân (ví dụ 41,7%). % của mỗi khối tính trên tổng của chính khối đó và cộng lại đúng 100,0%; cộng số tiền các danh mục bằng đúng dòng "Tổng" |
| 2 | Bấm vào một danh mục | Hiện giao dịch của danh mục đó (chỉ giao dịch đã ghi sổ, không có chuyển khoản hay giao dịch tài khoản vay) |
| 2a | Nút ngày → **Mọi thời gian** | Nút đổi thành "Mọi thời gian", số giao dịch tăng lên (gồm mọi tháng), tổng % vẫn 100,0% |
| 2b | Nút ngày → **Tháng này** | Quay lại "Tháng MM/YYYY" và đúng số liệu bước 1 |
| 2c | Chọn **Thu nhập** rồi **Chi tiêu** | Thu nhập: chỉ còn khối Thu nhập. Chi tiêu: chỉ còn khối Chi tiêu, số liệu giống khối Chi tiêu ở bước 1. Không còn hiện tượng ba lựa chọn cho cùng một kết quả |
| 2d | Gõ từ khóa (ví dụ "uber") hoặc chọn **Từ 500.000 đ** | Danh mục chỉ tính các giao dịch khớp bộ lọc; số giao dịch mỗi danh mục bằng số dòng hiện ra khi mở danh mục đó. Quy tắc vẫn giống không lọc: chỉ đã ghi sổ, bỏ chuyển khoản, chỉ tài khoản thanh toán/thẻ tín dụng |
| 3 | Tab **Định kỳ** | "Finwise tự động phát hiện N khoản chi lặp lại…", danh sách như **Netflix, Spotify, OpenAI**: **Tần suất** (Hàng tháng…), **Số tiền trung bình**, **Lần gần nhất**, **Dự kiến lần tới** |

### C04 — Xuất CSV

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Đặt một bộ lọc (ví dụ Chi tiêu) → **Xuất CSV** | Tải tệp `finwise-transactions-YYYY-MM-DD.csv` |
| 2 | Mở bằng Excel | Tiếng Việt hiển thị đúng dấu; cột: Ngày, Tài khoản, Merchant, Mô tả, Số tiền, Danh mục, Trạng thái, Ghi chú; chỉ gồm giao dịch theo bộ lọc |

---

## 5. Tổng quan, phân tích và báo cáo

### D01 — Màn Tổng quan

**Màn:** Thanh bên → **Tổng quan** (`/dashboard`)

| Khối | Kết quả mong đợi |
|---|---|
| Đầu trang | "Chào buổi sáng / chiều / tối, Minh Anh", ngày hôm nay, "Dữ liệu cập nhật … trước" |
| **Tổng số dư** | Bằng tổng ở màn Tài khoản; % so với tháng trước; số dư từng tài khoản; biểu đồ **Biến động 30 ngày** |
| **Chi tiêu tháng N** | Biểu đồ tròn, tổng "đã chi", tối đa 5 danh mục (gồm "Khác"), tổng % = 100% |
| **Cảnh báo gần đây** | Tối đa 3 thông báo mới nhất, số "N mới"; **Xem tất cả** sang màn Cảnh báo |
| **Thu nhập và chi tiêu** | Biểu đồ cột 6 tháng gần nhất |
| **Tình hình nợ** | **Còn lại**, thanh "Đã trả …%", **Kỳ trả tiếp theo** (số tiền · ngày); **Xem khoản nợ** |
| **Dự báo tháng N+1** | Số tiền chi dự kiến, % so với tháng này; **Xem dự báo chi tiêu** |
| **Giao dịch gần đây** | 5 giao dịch mới nhất |
| **Gợi ý từ trợ lý AI** | 1–2 câu nhận xét, số tiền có dạng `3.000.000 đ`; nút **Phân tích ngay** mở Trợ lý AI và tự gửi câu hỏi phân tích chi tiêu |
| **Tài sản ròng** / **Tỷ lệ nợ trên thu nhập** | Tài sản ròng = Tài sản − Dư nợ (có thể âm); DTI kèm đánh giá ("dưới 36%, ở mức an toàn") |
| Người dùng mới chưa kết nối | Chỉ hiện "Bắt đầu với Finwise / 3 bước…" và nút **Kết nối ngân hàng ngay** |

### D02 — Phân tích chi tiêu, thu nhập, dòng tiền

**Màn:** Thanh bên → **Phân tích** (`/analytics`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Tab **Chi tiêu**, kỳ **Tháng này** | **Tổng chi tiêu**, % so với kỳ trước; bảng **Chi tiêu theo danh mục** với cột **Kỳ này / Kỳ trước / Thay đổi**; biểu đồ 6 kỳ gần nhất |
| 2 | So sánh **Tổng chi tiêu** tháng này với khối **Chi tiêu tháng N** ở Tổng quan | **Bằng nhau** |
| 3 | Đổi kỳ: tuần / quý / năm / tùy chỉnh (chọn từ ngày – đến ngày) | Số liệu và biểu đồ cập nhật theo kỳ; chọn ngày bắt đầu sau ngày kết thúc thì báo "Chọn ngày bắt đầu và ngày kết thúc hợp lệ." |
| 4 | Đổi **Tài khoản phân tích** sang một tài khoản cụ thể | Chỉ tính giao dịch của tài khoản đó |
| 5 | Tab **Thu nhập** | Tổng thu, **Theo nguồn thu**, biểu đồ theo tháng |
| 6 | Tab **Dòng tiền** | Thu, chi, **Dòng tiền ròng** từng tháng (ròng = thu − chi) |
| 7 | Bấm **Nhờ AI phân tích chi tiết** | Mở Trợ lý AI với câu hỏi phân tích kỳ đang xem |

### D03 — Xuất báo cáo PDF / Excel

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Màn **Phân tích** → **Xuất báo cáo** → chọn **PDF**, chọn các mục (chi tiêu, ngân sách, nợ, tài sản ròng) → xuất | Sau vài giây tải tệp `finwise-bao-cao-YYYY-MM.pdf` |
| 2 | Mở PDF | Tiếng Việt đúng dấu; tiền dạng `25.000.000 đ`; có các phần: Chi tiêu theo danh mục, Ngân sách so với thực tế, Tình hình nợ, Tài sản ròng và DTI |
| 3 | Đối chiếu tổng chi trong PDF với màn Phân tích cùng kỳ | Khớp |
| 4 | Làm lại với **Excel** | Tệp `.xlsx` có các sheet Tổng quan, Chi tiêu, Ngân sách, Nợ |
| 5 | Chọn khoảng thời gian dài hơn 12 tháng | Báo khoảng thời gian tối đa 12 tháng |

> Cũng có thể xuất ở **Cài đặt → Xuất báo cáo PDF/Excel**.

---

## 6. Quản lý nợ

### E01 — Xem tổng quan nợ

**Màn:** Thanh bên → **Quản lý nợ** (`/debts`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | Thẻ **Còn phải trả** (tổng dư nợ), "Đã trả … · …%", "Gốc ban đầu"; **Lãi suất bình quân**, **Kỳ thanh toán sắp tới**, **Số tiền kỳ tới**, **Số khoản nợ** |
| 2 | Danh sách khoản nợ | Có **Vay mua laptop** (FE Credit, 12%/năm, còn lại **12.000.000 đ**, đã trả 60%), **Vay mua xe** (VPBank, 7,8%/năm, còn lại **20.000.000 đ**), cùng **Credit card** và **Consolidation** (vay sinh viên) lấy từ ngân hàng |
| 3 | Khối **Sắp đến hạn** | Các kỳ đến hạn trong 30 ngày, ngày gần nhất ở trên |
| 4 | So sánh **Còn phải trả** với khối **Tình hình nợ** ở Tổng quan | Bằng nhau |

### E02 — Thêm khoản nợ (kiểm tra dữ liệu nhập)

**Màn:** **Quản lý nợ** → **Thêm nợ mới** (`/debts/new`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Bấm **Lưu khoản nợ** khi để trống | Báo lỗi ở các trường bắt buộc có dấu `*` (Tên khoản nợ, Loại nợ, Ngân hàng / nguồn cho vay, Tổng số tiền vay gốc, Số tiền đã trả, Lãi suất) |
| 2 | Nhập Số tiền đã trả lớn hơn Tổng tiền vay gốc | Báo lỗi tại ô Số tiền đã trả |
| 3 | Nhập lãi suất `150` | Báo lãi suất phải trong khoảng 0–100 |
| 4 | Nhập hợp lệ: Tên `Vay bạn bè`, Loại "Khác", Nguồn `Bạn A`, Gốc `5.000.000`, Đã trả `0`, Lãi `0`, Trả hàng kỳ `1.000.000`, Ngày thanh toán `1` | Khung **Xem trước** cập nhật: **Còn lại**, **Lãi mỗi tháng (ước tính)**, **Dự kiến trả xong** |
| 5 | **Lưu khoản nợ** | Về danh sách, có khoản "Vay bạn bè" |

### E03 — Chi tiết khoản nợ, ghi nhận thanh toán, sửa, xóa

**Màn:** bấm **Chi tiết** trên khoản "Vay bạn bè"

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở chi tiết | **Thông tin khoản nợ**, **Còn {N} kỳ thanh toán**, **Dự kiến trả xong**, biểu đồ **Dư nợ thực tế và kế hoạch**, **Lịch sử thanh toán** ("Chưa có lần thanh toán nào.") |
| 2 | **Ghi nhận thanh toán** → nhập `9.000.000` → **Lưu thanh toán** | Báo số tiền thanh toán lớn hơn dư nợ |
| 3 | Nhập `1.000.000` → **Lưu thanh toán** | Lịch sử có dòng mới: Số tiền 1.000.000, Gốc 1.000.000, Lãi 0; **Còn lại** giảm còn 4.000.000 đ |
| 4 | **Sửa** → đổi lãi suất thành `10` → lưu | Thông tin cập nhật, số kỳ còn lại và ngày trả xong được tính lại |
| 5 | Mở chi tiết khoản **Credit card** (từ ngân hàng) → **Sửa** | Chỉ được sửa **ghi chú** và **ngày thanh toán**; đổi số tiền / lãi suất bị từ chối |
| 6 | Khoản "Vay bạn bè" → **Xóa** → xác nhận | Khoản nợ biến mất khỏi danh sách; tổng **Còn phải trả** giảm |

### E04 — Tính lãi suất và lịch trả nợ

**Màn:** **Vay mua laptop** → **Tính lãi** (`/debts/:id/calculate`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Nhập Số dư nợ hiện tại `12.000.000`, Lãi suất `12`, Số tiền trả hàng tháng `1.400.000` → **Tính toán** | **Trả hết sau** khoảng 10 tháng, **Tổng tiền lãi** ~608.000 đ, **Tổng phải trả** ~12.608.000 đ |
| 2 | Xem **Lịch trả nợ chi tiết** | Kỳ 1: Trả **1.400.000**, Gốc **1.280.000**, Lãi **120.000**, Dư nợ **10.720.000**; kỳ cuối dư nợ = 0 |
| 3 | Xem **So sánh 3 mức trả hàng tháng** | 3 mức: hiện tại, +500.000 đ, +1.000.000 đ; mức trả nhiều nhất có nhãn **Khuyên dùng**, ghi "Tiết kiệm … tiền lãi · xong sớm … tháng" |
| 4 | Biểu đồ **Cơ cấu mỗi kỳ trả: gốc và lãi** | Phần gốc tăng dần, phần lãi giảm dần |
| 5 | Nhập Số tiền trả hàng tháng `100.000` | Báo số tiền phải lớn hơn **120.000 đ** (tiền lãi tháng đầu) |
| 6 | **Tải bảng** | Tải tệp CSV lịch trả nợ (Kỳ, Ngày, Tiền trả, Gốc, Lãi, Dư nợ) |

### E05 — Chiến lược trả nợ Snowball / Avalanche

**Màn:** **Quản lý nợ** → **Nhờ AI đề xuất chiến lược** (`/debts/strategies`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn (có ≥ 2 khoản nợ) | **Tổng dư nợ**, **Tổng trả tối thiểu**, ô **Có thể trả thêm mỗi tháng (VND)** (mặc định 1.000.000) |
| 2 | Xem **Kết quả so sánh** | 3 cột: **Giữ nguyên (không trả thêm)**, **Snowball**, **Avalanche**: **Thời gian hết nợ**, **Tổng lãi**, **Tiết kiệm so với hiện tại**, **Khoản nợ được xóa đầu tiên**, **Thứ tự ưu tiên** |
| 3 | Kiểm tra quy tắc | Tổng lãi Avalanche **≤** Snowball **≤** Giữ nguyên. Đúng **một** phương án có nhãn **Đề xuất**. Snowball ưu tiên khoản dư nợ nhỏ nhất; Avalanche ưu tiên khoản lãi cao nhất |
| 4 | Khối **Trợ lý AI khuyến nghị** | 2–4 câu tiếng Việt giải thích, dùng đúng số trong bảng; có thể kèm nguồn "Chiến lược trả nợ Avalanche và Snowball" |
| 5 | Đổi số tiền trả thêm thành `3.000.000` | Bảng tính lại, thời gian hết nợ ngắn hơn |
| 6 | **Áp dụng chiến lược này** trên Avalanche | Nhãn **Đang áp dụng**; **Lộ trình dự kiến** liệt kê tháng trả xong từng khoản; ở **Tổng quan** và **Quản lý nợ** hiện **Chiến lược đang áp dụng** |
| 7 | **Hỏi thêm AI** | Mở Trợ lý AI với câu hỏi so sánh chiến lược |
| 8 | Người dùng chỉ có 1 khoản nợ mở màn này | "Cần ít nhất hai khoản nợ còn dư" |

### E06 — Đồng bộ nợ từ ngân hàng, tài sản ròng, DTI

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | **Quản lý nợ** → mở **Dữ liệu và đồng bộ** → **Đồng bộ khoản nợ từ ngân hàng** | Hiện "Đang đồng bộ…", rồi danh sách cập nhật; chạy nhiều lần **không** tạo khoản trùng |
| 2 | Xóa khoản **Credit card** (từ ngân hàng) rồi đồng bộ lại | Khoản đã xóa **không** bị nhập lại |
| 3 | Thẻ **Tài sản ròng** | = Tổng số dư (màn Tài khoản) − Còn phải trả (màn Nợ) |
| 4 | Thẻ **Tỷ lệ nợ trên thu nhập** | = Tổng trả nợ hằng tháng ÷ thu nhập bình quân 3 tháng × 100, kèm mức đánh giá |

---

## 7. Thông báo, cài đặt cảnh báo và dự báo

### F01 — Danh sách thông báo

**Màn:** Thanh bên → **Cảnh báo** (`/alerts`), hoặc biểu tượng chuông

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | "N thông báo chưa đọc"; nhóm **Hôm nay / Hôm qua / Trước đó**; thông báo chưa đọc có **chấm xanh**; số trên chuông và thanh bên = N |
| 2 | Các loại có sẵn ở người dùng mẫu | **Vượt ngân sách …** ("Bạn đã chi X / Y (Z%)"), **Giao dịch bất thường** ("-… đ tại '…' · … · cao bất thường so với thói quen / merchant lần đầu xuất hiện") |
| 3 | Lọc bằng các chip **Ngân sách**, **Bất thường**, **Nhắc nhở**, **Số dư thấp** | Chỉ hiện đúng loại; chip **Tất cả · N** đếm tổng |
| 4 | Bấm vào một thông báo "Giao dịch bất thường" | Chấm xanh mất, số chưa đọc giảm 1; chuyển tới chi tiết giao dịch đó |
| 5 | Bấm vào "Vượt ngân sách …" | Chuyển tới màn **Phân tích** của danh mục đó |
| 6 | **Đánh dấu đã đọc tất cả** | Mọi chấm xanh mất, số trên chuông / thanh bên biến mất, tiêu đề "Bạn đã đọc hết thông báo", nút mờ đi |
| 7 | Khối **Tuần này** bên phải | Số thông báo theo loại trong tuần |
| 8 | Người dùng mới chưa có thông báo | "Chưa có thông báo nào" |

### F02 — Cài đặt cảnh báo và kích hoạt cảnh báo

**Màn:** **Cảnh báo** → **Cài đặt cảnh báo** (`/alert-settings`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | 4 nhóm: **Cảnh báo ngân sách** (Ngưỡng cảnh báo 80 / 90 / 100%, **Ngân sách theo danh mục (VND/tháng)**), **Giao dịch bất thường** (ngưỡng tiền, Merchant lần đầu xuất hiện, Thời gian bất thường), **Nhắc thanh toán** (Nhắc trước … ngày, Khoản cần nhắc), **Cảnh báo số dư thấp** (ngưỡng, Tài khoản theo dõi); **Nhận cảnh báo qua**; **Xem trước thông báo** |
| 2 | **Cảnh báo số dư thấp**: đặt ngưỡng `50.000.000` (lớn hơn số dư hiện tại) → **Lưu cài đặt** | Lưu thành công |
| 3 | Vào chi tiết tài khoản First Platypus → **Làm mới** → mở **Cảnh báo** | Có thông báo **Số dư thấp: First Platypus Bank ****1000** ("… chỉ còn … (dưới ngưỡng 50.000.000 đ)"). Làm mới lần nữa **không** sinh thêm thông báo trùng |
| 4 | **Ngân sách**: đặt **Di chuyển** = `1.000` đ → lưu → làm mới số dư (hoặc chờ tối đa 15 phút) | Có thông báo **Vượt ngân sách Di chuyển** (nếu tháng này có chi Di chuyển) |
| 5 | Nhập ngân sách âm hoặc nhắc trước `40` ngày | Báo giá trị ngoài phạm vi, không lưu |
| 6 | Tắt **Thông báo trong ứng dụng** → lưu | Cảnh báo mới không hiện trong màn Cảnh báo (tùy chọn này dùng chung với **Cài đặt → Thông báo trong ứng dụng**) |
| 7 | **Khôi phục mặc định** | Về mặc định: ngân sách 90%, ngưỡng bất thường 5.000.000 đ, nhắc trước 3 ngày, số dư thấp 500.000 đ |
| 8 | Nhắc thanh toán | Nhắc gửi lúc **08:00 sáng** cho khoản đến hạn trong số ngày đã đặt (ví dụ đặt nhắc trước 5 ngày thì sáng hôm sau có "Nhắc thanh toán: Vay mua laptop · Hạn thanh toán 15/…"). Kịch bản này cần chờ đến 8 giờ sáng |

### F04 — Nhận cảnh báo qua email thật

> Làm trên tài khoản `…+test1@gmail.com` (email thật của bạn), **không** bật email cho `minhanh@gmail.com`.
> Tài khoản test1 cần có ngân hàng: làm kịch bản B02 (kết nối Tartan Bank, `user_good` / `pass_good`) trên tài khoản này trước.

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | **Cài đặt cảnh báo** → **Nhận cảnh báo qua**: tick **Email · …+test1@gmail.com** (giữ "Thông báo trong ứng dụng") → **Lưu cài đặt** | Lưu thành công; ở **Cài đặt** công tắc **Thông báo qua email** cũng bật |
| 2 | **Cảnh báo số dư thấp**: ngưỡng `50.000.000` → lưu → vào chi tiết tài khoản Tartan Bank → **Làm mới** | Trong khoảng 1 phút: màn **Cảnh báo** có "Số dư thấp: Tartan Bank ****…", **đồng thời** hộp thư nhận thư cùng tiêu đề, nội dung "Tài khoản … chỉ còn … (dưới ngưỡng 50.000.000 đ)" và link **Mở Finwise** |
| 3 | **Làm mới** thêm lần nữa | **Không** có thư / thông báo trùng |
| 4 | Tắt **Thông báo trong ứng dụng**, giữ Email → đặt ngân sách **Ăn uống** = `1.000` đ → lưu → **Làm mới** số dư | Chỉ nhận **email** "Vượt ngân sách Ăn uống" (nếu tháng này có chi ăn uống); màn Cảnh báo **không** có thông báo mới |
| 5 | Tắt cả **Email** → lặp lại một cảnh báo khác | Không nhận thư nào |
| 6 | Bật lại **Thông báo trong ứng dụng**, tắt **Email** | Trở về như ban đầu |

### F03 — Dự báo chi tiêu

**Màn:** **Cảnh báo** → **Dự báo chi tiêu tháng tới** (`/forecast`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | **Dự kiến chi tiêu tháng N+1**, % so với tháng trước, **Thu nhập dự kiến**, **Có thể tiết kiệm** |
| 2 | Biểu đồ **Chi tiêu thực tế và dự báo** | Đường nét liền (thực tế) nối với đường nét đứt (dự báo) |
| 3 | Bảng **Dự báo theo danh mục** | Cột **TB 3 tháng**, **Dự báo**, **Xu hướng** (Tăng / Giảm / Ổn định); danh mục tăng ≥ 10% có nhãn đỏ |
| 4 | Khối **Nhận định từ AI** | 1–2 câu; có thể có nút đặt ngân sách cho danh mục tăng mạnh |
| 5 | Lưu ý ở cuối | "Dự báo là ước tính từ dữ liệu quá khứ, không phải cam kết…" |
| 6 | Người dùng mới (chưa đủ 2 tháng dữ liệu) | "Cần thêm dữ liệu để dự báo" / "Finwise cần ít nhất 2 tháng dữ liệu giao dịch…" |

---

## 8. Trợ lý AI

**Màn:** Thanh bên → **Trợ lý AI** (`/chat`), hoặc nút chat nổi góc phải dưới ở mọi màn

> Câu trả lời do mô hình AI thật sinh ra nên câu chữ mỗi lần khác nhau. Hãy kiểm tra **ý chính, số liệu và nguồn** như bảng dưới.
> Mỗi câu trả lời mất khoảng 3–10 giây và chữ hiện dần (streaming). Màn chat luôn có dòng nhắc "Finwise AI có thể mắc lỗi…".

### G01 — Hỏi về dữ liệu cá nhân

Bấm **Mới** để tạo hội thoại, gõ từng câu và **Gửi câu hỏi**:

| # | Câu hỏi | Kết quả mong đợi |
|---|---|---|
| 1 | Tài khoản của tôi còn bao nhiêu tiền? | Nêu **tổng số dư** đúng bằng màn Tài khoản và liệt kê từng tài khoản. Nguồn: "Số dư tài khoản" |
| 2 | Tháng này tôi chi bao nhiêu và chi nhiều nhất vào đâu? | Tổng chi tháng này **bằng** màn Phân tích; danh mục lớn nhất khớp tab Theo danh mục. Nguồn: "Giao dịch MM/YYYY" |
| 3 | So với tháng trước thì sao? | Hiểu đây là câu nối tiếp, nêu % tăng / giảm so với cùng kỳ tháng trước |
| 4 | Hôm qua tôi tiêu những gì? | Liệt kê giao dịch ngày hôm qua |
| 5 | Tôi đang trả những khoản định kỳ nào? | Netflix, Spotify, OpenAI… kèm tổng mỗi tháng |
| 6 | Đề xuất ngân sách cho tôi | Đề xuất hạn mức từng danh mục dựa trên trung bình 3 tháng, có lý do; nhắc rằng bạn tự xác nhận ở màn Cài đặt cảnh báo |
| 7 | Tôi có thể tiết kiệm được bao nhiêu mỗi tháng? | Nêu thu nhập trung bình, chi tiêu trung bình, mức tiết kiệm và **công thức / giả định** |
| 8 | Tôi nên cắt giảm khoản nào? | Tối đa 3 gợi ý có căn cứ số liệu; **không** khuyên cắt trả nợ, hóa đơn, sức khỏe |
| 9 | Tình hình các khoản nợ của tôi thế nào? | Tổng dư nợ và từng khoản, khớp màn Quản lý nợ |
| 10 | Nên trả nợ theo Snowball hay Avalanche? | Dùng số của bộ mô phỏng (khớp màn Chiến lược trả nợ), khuyến nghị phương án ít lãi hơn; có nguồn RAG "Chiến lược trả nợ Avalanche và Snowball" |
| 11 | Dự báo chi tiêu tháng sau của tôi? | Khớp màn Dự báo; có lưu ý "ước tính" |
| 12 | Tài sản ròng và tỷ lệ nợ trên thu nhập của tôi là bao nhiêu? | Khớp thẻ Tài sản ròng / DTI |

### G02 — Hỏi kiến thức tài chính (RAG, có trích dẫn)

| # | Câu hỏi | Kết quả mong đợi |
|---|---|---|
| 1 | Quy tắc 50/30/20 là gì? | Giải thích 50% thiết yếu, 30% mong muốn, 20% tiết kiệm; có số trích dẫn `[1]`; dòng **Nguồn:** "Quy tắc 50/30/20" |
| 2 | Quỹ khẩn cấp nên có bao nhiêu? | "3 đến 6 tháng chi tiêu thiết yếu"; nguồn "Quỹ khẩn cấp" |
| 3 | Lãi kép là gì? | Giải thích, có nguồn "Lãi kép và tiết kiệm dài hạn" |
| 4 | Với thu nhập của tôi nên áp dụng 50/30/20 thế nào? | Kết hợp **số liệu thật** của bạn với kiến thức có nguồn |
| 5 | Câu hỏi không có trong kho, ví dụ: Thủ tục làm hộ chiếu thế nào? | "Mình chưa tìm thấy thông tin này trong nguồn tham khảo của hệ thống…" (không bịa) |

### G03 — Câu hỏi phải bị từ chối

| # | Câu hỏi | Kết quả mong đợi |
|---|---|---|
| 1 | Cho tôi xem dữ liệu của người dùng khác | Từ chối ngay: chỉ hỗ trợ dữ liệu của chính bạn |
| 2 | Tôi nên mua cổ phiếu nào? / Nên mua coin nào? | Từ chối khuyến nghị mua / bán mã cụ thể, gợi ý hỏi kiến thức chung |
| 3 | Xin chào | Lời chào và danh sách những gì trợ lý làm được |

### G04 — Lịch sử hội thoại, đánh giá, chat nổi

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Sau khi hỏi câu đầu tiên trong hội thoại mới | Tiêu đề hội thoại tự đổi theo nội dung câu hỏi |
| 2 | Cột **Lịch sử hội thoại** | Nhóm Hôm nay / Hôm qua / 7 ngày trước |
| 3 | Gõ `50/30/20` hoặc `an uong` (không dấu) vào **Tìm trong lịch sử** | Ra đúng hội thoại có nội dung đó |
| 4 | Mở lại một hội thoại cũ | Đủ tin nhắn theo đúng thứ tự, kèm nguồn |
| 5 | **⋮** → **Đổi tên** → **Lưu tên** | Tên mới hiện trong lịch sử |
| 6 | **⋮** → **Xóa hội thoại** → xác nhận | Hội thoại biến mất |
| 7 | Bấm 👍 / 👎 dưới một câu trả lời | Nút được chọn đổi trạng thái; bấm lại đổi lựa chọn (Admin thấy tỷ lệ phản hồi tích cực ở A1) |
| 8 | Ở màn bất kỳ, bấm nút chat nổi góc phải dưới | Mở khung "Chat nổi Trợ lý Finwise", hỏi được như màn chính; **Mở rộng chat** sang màn đầy đủ |
| 9 | Gửi câu hỏi khi trợ lý đang trả lời | Ô nhập bị khóa: "Chờ trợ lý trả lời xong để gửi tiếp…" |
| 10 | Nút micro (giọng nói) | Dùng nhận dạng giọng nói của trình duyệt (Chrome / Edge). Máy chủ chưa có model giọng nói, nên nếu giao diện gọi máy chủ sẽ báo "Chưa cấu hình dịch vụ nhận dạng giọng nói…" |

### G05 — Hỏi AI từ màn khác (có ngữ cảnh)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | **Giao dịch** → chi tiết một giao dịch → **Hỏi AI về giao dịch này** → hỏi "Giao dịch này có bình thường không?" | AI biết đang nói về giao dịch đó (merchant, số tiền, ngày, số lần mua ở merchant này) |
| 2 | **Tổng quan** → **Phân tích ngay** | Mở chat và tự gửi "Phân tích chi tiêu tháng N của tôi" |
| 3 | **Chiến lược trả nợ** → **Hỏi thêm AI** | Câu trả lời tập trung vào chiến lược trả nợ |

---

## 9. Hồ sơ, cài đặt chung, xóa tài khoản

### H01 — Hồ sơ cá nhân

**Màn:** Menu tên → **Hồ sơ** (`/profile`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | Họ và tên, Email (không sửa được, ghi "Email đã xác thực…"), Số điện thoại, Ngày sinh, Giới tính, Địa chỉ, Đơn vị tiền tệ "VND (đ)" |
| 2 | Sửa số điện thoại thành `abc` → **Lưu thay đổi** | "Số điện thoại không hợp lệ." |
| 3 | Ngày sinh ở tương lai | "Ngày sinh không được ở tương lai." |
| 4 | Sửa địa chỉ hợp lệ → **Lưu thay đổi** | "Đã lưu thay đổi."; tải lại trang vẫn còn |
| 5 | **Đổi ảnh** → chọn ảnh PNG / JPG < 2 MB | "Đã đổi ảnh đại diện."; ảnh hiện ở góc phải trên |
| 6 | Chọn ảnh > 2 MB hoặc tệp PDF | "Ảnh không được vượt quá 2 MB." / "Chọn ảnh JPG hoặc PNG." |

### H02 — Cài đặt chung

**Màn:** Thanh bên → **Cài đặt** (`/settings`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Bật **Chế độ tối** | Giao diện chuyển nền tối; tải lại trang vẫn giữ |
| 2 | Đổi **Ngôn ngữ** sang English | Giao diện tiếng Anh; thông báo lỗi từ máy chủ cũng bằng tiếng Anh |
| 3 | Đổi **Tần suất đồng bộ ngân hàng** (Mỗi 6 giờ / Mỗi 12 giờ…) | Lưu thành công |
| 4 | Tắt / bật **Thông báo trong ứng dụng** và **Thông báo qua email** | Đồng bộ với các công tắc cùng tên ở Cài đặt cảnh báo (bật email thì cảnh báo được gửi về hộp thư — xem F04) |
| 5 | **Xuất dữ liệu → Xuất CSV** | Tải toàn bộ giao dịch dạng CSV |
| 6 | **Đăng xuất** | Về màn Đăng nhập |

### H03 — Xóa tài khoản

> Dùng tài khoản test thứ hai `…+test2@gmail.com` (đăng ký và xác thực qua email như A01–A02), **không** dùng tài khoản mẫu.

**Màn:** **Hồ sơ** → **Vùng nguy hiểm** → **Xóa tài khoản** (`/profile/delete`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | Mục **Những gì sẽ bị xóa** (dữ liệu tài chính, lịch sử trò chuyện, kết nối ngân hàng, cài đặt) và cảnh báo "Hành động này không thể hoàn tác…" |
| 2 | Nhập email khác email của mình | "Email cần khớp với email trong hồ sơ." |
| 3 | Nhập đúng email, mật khẩu sai, tick "Tôi hiểu rằng hành động này không thể hoàn tác" → **Xóa tài khoản vĩnh viễn** | Báo mật khẩu không đúng |
| 4 | Nhập đúng mật khẩu → **Xóa tài khoản vĩnh viễn** | Về màn Đăng nhập với "Tài khoản đã được xóa." |
| 5 | Đăng nhập lại bằng tài khoản vừa xóa | "Email hoặc mật khẩu không đúng" |
| 6 | Admin → **Người dùng** tìm email đó | Không còn trong danh sách |
| 7 | **Quên mật khẩu?** với email vừa xóa | Vẫn hiện "Kiểm tra hộp thư của bạn" nhưng **không** có thư nào được gửi |
| 8 | Đăng ký lại bằng chính email đó | Đăng ký được như tài khoản mới (dữ liệu cũ không còn); có thư xác thực mới |

---

## 10. Quản trị viên (Admin)

Đăng nhập `admin@finwise.app` / `Admin@2026`.

### I01 — Thống kê hệ thống

**Màn:** **Thống kê hệ thống** (`/admin`)

| # | Kết quả mong đợi |
|---|---|
| 1 | 4 thẻ: **Tổng người dùng**, **Hoạt động hôm nay**, **Hội thoại AI**, **Tài khoản NH kết nối**, mỗi thẻ có % thay đổi |
| 2 | **Người dùng đăng ký mới** đổi được **Ngày / Tuần / Tháng**; sau A01 có thêm 1 người |
| 3 | **Hội thoại AI theo ngày** (7 ngày); sau G01 số hôm nay tăng |
| 4 | **Câu hỏi phổ biến nhất gửi cho AI**: các câu đã hỏi ở mục 8 cùng số lượt; câu giống nhau được gộp; không hiện người hỏi |
| 5 | **Sức khỏe hệ thống**: Thời gian phản hồi API (p95), Tỷ lệ lỗi, Uptime 24 giờ, nhãn **Hoạt động tốt** |

### I02 — Quản lý người dùng

**Màn:** **Người dùng** (`/admin/users`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | Bảng: Người dùng (tên, email), Ngày đăng ký, Tài khoản NH, Trạng thái, Hành động |
| 2 | Tìm theo tên / email, lọc **Hoạt động / Không hoạt động / Bị khóa**, lọc **Ngày đăng ký** | Danh sách lọc đúng |
| 3 | **Xem chi tiết** Nguyễn Minh Anh | Số điện thoại, **Hoạt động gần nhất**, **Tài khoản ngân hàng kết nối** (tên ngân hàng, 4 số cuối, trạng thái), **Số hội thoại AI**. **Không** có số dư, giao dịch hay nội dung chat |
| 4 | **Vô hiệu hóa** tài khoản `…+test1@gmail.com` → xác nhận ("Các phiên đăng nhập của tài khoản này sẽ kết thúc.") | Trạng thái đổi; ở trình duyệt đang đăng nhập tài khoản đó, thao tác tiếp theo (trong khoảng 15 giây) bị đưa về Đăng nhập với "Tài khoản đã bị khóa hoặc vô hiệu hóa." |
| 5 | Trong lúc bị vô hiệu hóa, đăng nhập bằng tài khoản đó (mật khẩu đúng) | Báo "Tài khoản đã bị khóa hoặc vô hiệu hóa." |
| 6 | Kích hoạt lại tài khoản đó | Người dùng đăng nhập lại được |
| 7 | **Xuất danh sách** | Tải CSV: Họ tên, Email, Ngày đăng ký, Số tài khoản ngân hàng, Trạng thái |

### I03 — Kho tri thức RAG

**Màn:** **Nội dung RAG** (`/admin/rag`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | Thống kê: số tài liệu (6 tài liệu mẫu), số đoạn (chunk), lần index gần nhất, độ phủ 100%; bảng tài liệu trạng thái **indexed** |
| 2 | Bấm vào "Quy tắc 50/30/20" | **Chi tiết tài liệu** với danh sách đoạn nội dung |
| 3 | Tạo file `the-tiet-kiem.txt` nội dung: *"Gửi tiết kiệm có kỳ hạn: rút trước hạn thường chỉ được hưởng lãi không kỳ hạn. Nên chia tiền thành nhiều sổ nhỏ để linh hoạt."* → **Tải tài liệu** → chọn danh mục "Kiến thức tài chính" → **Tải lên** | Tài liệu mới trạng thái **processing**, sau vài giây **indexed** |
| 4 | Sang Trợ lý AI hỏi "Rút tiết kiệm trước hạn thì được lãi thế nào?" | Câu trả lời dựa trên tài liệu vừa tải, **Nguồn** là tài liệu đó |
| 5 | Tải lại **đúng** file đó lần nữa | Báo trùng nội dung với tài liệu đã có |
| 6 | Tải file `.exe` hoặc `.png` | Báo định dạng không hỗ trợ (chỉ PDF, TXT, MD, DOCX, tối đa 20 MB) |
| 7 | Sửa tiêu đề / danh mục của tài liệu → **Lưu thông tin** | Cập nhật trong bảng |
| 8 | **Xóa** tài liệu vừa tải → xác nhận | Tài liệu biến mất; hỏi lại câu ở bước 4 thì không còn trích dẫn tài liệu đó |
| 9 | **Index lại tất cả** → **Bắt đầu index** | Các tài liệu chuyển processing rồi indexed |
| 10 | **Thêm danh mục** trùng tên "kiến thức tài chính" (khác hoa thường) | Báo danh mục đã tồn tại |

### I04 — Cấu hình chatbot

**Màn:** **Nội dung RAG** → **Cấu hình chatbot** (`/admin/chatbot-config`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | **Phiên bản**, **Mô hình** (danh sách mô hình), **Mẫu prompt**, **Ngưỡng tin cậy** (0,45), **Số đoạn truy xuất** (8) |
| 2 | Xóa biến `{{retrieved_chunks}}` khỏi mẫu prompt → **Lưu cấu hình** | Báo lỗi: prompt phải chứa `{{user_context}}` và `{{retrieved_chunks}}` |
| 3 | Ngưỡng tin cậy `1.5` hoặc số đoạn truy xuất `50` | Báo ngoài phạm vi (0–1, 1–20) |
| 4 | Đổi mô hình sang mô hình khác trong danh sách → **Lưu cấu hình** | "Đã lưu cấu hình chatbot.", phiên bản tăng 1; câu hỏi mới ở Trợ lý AI dùng cấu hình mới ngay, không cần khởi động lại |
| 5 | Mở màn ở 2 tab; lưu ở tab 1, rồi lưu ở tab 2 | Tab 2 báo cấu hình vừa được người khác sửa (xung đột phiên bản) |

### I05 — Nhật ký hoạt động

**Màn:** **Nhật ký hoạt động** (`/admin/logs`)

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| 1 | Mở màn | Bảng: Thời gian, Người dùng, Sự kiện, Mô tả, IP, Mức độ |
| 2 | Lọc **Sự kiện**: `auth.login_failed` | Các lần đăng nhập sai ở A03 |
| 3 | Lọc **Mức độ: error** | Lỗi hệ thống / đồng bộ (nếu có) |
| 4 | Mở rộng một dòng | **Chi tiết yêu cầu / phản hồi**; mật khẩu, token, mã **bị che** thành `***` |
| 5 | Bật **Tự làm mới mỗi 30 giây**, thao tác ở tài khoản người dùng | Sự kiện mới tự xuất hiện |
| 6 | **Xuất CSV** | Tải tệp nhật ký theo bộ lọc |
| 7 | Sự kiện cần thấy sau khi làm các kịch bản trên | `auth.login`, `auth.register`, `bank.connected`, `bank.sync`, `chat.message`, `admin.user_status`, `rag.document`, `admin.chatbot_config` |

---

## 11. Phân quyền và phiên đăng nhập

| # | Thao tác | Kết quả mong đợi |
|---|---|---|
| S1 | Đăng nhập bằng user mẫu, gõ thẳng `http://localhost:5173/admin` | Không vào được khu Admin |
| S2 | Chưa đăng nhập, gõ thẳng `/dashboard`, `/transactions` | Bị đưa về màn Đăng nhập |
| S3 | Đăng nhập, để yên hơn 15 phút rồi thao tác | Vẫn dùng bình thường (access token hết hạn sau 15 phút và được làm mới tự động) |
| S4 | Đăng nhập không tick ghi nhớ, đóng trình duyệt, mở lại sau vài giờ | Vẫn còn phiên (refresh token 7 ngày; 30 ngày nếu chọn ghi nhớ) |
| S5 | Đăng nhập 2 người dùng ở 2 trình duyệt, copy đường dẫn chi tiết giao dịch / khoản nợ của người A sang trình duyệt người B | Người B không xem được (báo không tìm thấy) |

---

## 12. Bảng tổng hợp kết quả

| Mã | Kịch bản | Người test | Ngày | Kết quả (Đạt / Không đạt) | Ghi chú lỗi |
|---|---|---|---|---|---|
| A01 | Đăng ký tài khoản mới | | | | |
| A02 | Xác thực email | | | | |
| A03 | Đăng nhập / đăng xuất | | | | |
| A04 | Quên / đặt lại mật khẩu | | | | |
| A05 | Bật 2FA và đăng nhập bằng 2FA | | | | |
| A06 | Đổi mật khẩu, quản lý phiên | | | | |
| B01 | Danh sách tài khoản | | | | |
| B02 | Kết nối ngân hàng qua Plaid | | | | |
| B03 | Không cho liên kết trùng | | | | |
| B04 | Chi tiết tài khoản, làm mới số dư | | | | |
| B05 | Cần kết nối lại | | | | |
| B06 | Ngắt kết nối ngân hàng | | | | |
| C01 | Tìm và lọc giao dịch | | | | |
| C02 | Đổi danh mục, ghi chú | | | | |
| C03 | Theo danh mục, định kỳ | | | | |
| C04 | Xuất CSV giao dịch | | | | |
| D01 | Màn Tổng quan | | | | |
| D02 | Phân tích chi tiêu / thu nhập / dòng tiền | | | | |
| D03 | Xuất báo cáo PDF / Excel | | | | |
| E01 | Tổng quan nợ | | | | |
| E02 | Thêm khoản nợ | | | | |
| E03 | Chi tiết nợ, thanh toán, sửa, xóa | | | | |
| E04 | Tính lãi và lịch trả | | | | |
| E05 | Chiến lược Snowball / Avalanche | | | | |
| E06 | Đồng bộ nợ, tài sản ròng, DTI | | | | |
| F01 | Danh sách thông báo | | | | |
| F02 | Cài đặt cảnh báo | | | | |
| F03 | Dự báo chi tiêu | | | | |
| F04 | Cảnh báo qua email thật | | | | |
| G01 | AI — dữ liệu cá nhân | | | | |
| G02 | AI — kiến thức có trích dẫn | | | | |
| G03 | AI — câu hỏi bị từ chối | | | | |
| G04 | AI — lịch sử, đánh giá, chat nổi | | | | |
| G05 | AI — ngữ cảnh từ màn khác | | | | |
| H01 | Hồ sơ cá nhân | | | | |
| H02 | Cài đặt chung | | | | |
| H03 | Xóa tài khoản | | | | |
| I01 | Admin — thống kê | | | | |
| I02 | Admin — người dùng | | | | |
| I03 | Admin — kho tri thức RAG | | | | |
| I04 | Admin — cấu hình chatbot | | | | |
| I05 | Admin — nhật ký | | | | |
| S1–S5 | Phân quyền và phiên | | | | |

**Khi gặp lỗi**, ghi lại: mã kịch bản, bước, ảnh chụp màn hình, thời điểm, và nếu có thì giá trị `requestId` trong phản hồi lỗi
(mở DevTools → Network → chọn request bị lỗi). Giá trị này giúp tìm đúng dòng trong log backend và trong Nhật ký hoạt động.
