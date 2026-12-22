# Tài liệu vấn đáp dự án BookStore

Ứng dụng bán sách trực tuyến trên Android (Java), đồ án môn Lập trình thiết bị di động.

Tài liệu này giải thích dự án làm gì, code chạy qua những file nào và dữ liệu được lưu ở đâu. Nội dung viết theo code trong repo, chưa đối chiếu bằng cách chạy app. Ký hiệu như [`OrderRepository.java:40`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L40) nghĩa là dòng 40 của file đó; số dòng có thể lệch nếu code được sửa sau này.

**Cách dùng khi ôn:** đọc phần 1 đến 3 để nắm tổng thể, phần 4 để hiểu từng luồng, sau đó tự trả lời phần 7 trước khi xem đáp án. Nên đọc kỹ phần 6 vì đó là những chỗ dễ bị hỏi khó.

## 1. Tóm tắt dự án

### 1.1. Dự án làm gì

BookStore là ứng dụng Android cho phép khách hàng tìm sách, đọc thử, thêm vào giỏ, đặt hàng, theo dõi đơn và chat với cửa hàng. Quản trị viên dùng chính ứng dụng đó để quản lý sách, danh mục, đơn hàng, người dùng và xem thống kê.

| Vai trò | Làm được gì |
|---|---|
| Khách hàng (`USER`) | Đăng ký, đăng nhập, tìm và lọc sách, quét mã, đọc thử, yêu thích, giỏ hàng, voucher, đặt hàng COD hoặc VietQR, hủy đơn, đánh giá, sổ địa chỉ, chat |
| Quản trị viên (`ADMIN`) | Xem thống kê, thêm/sửa/xóa sách và danh mục, duyệt đơn, khóa tài khoản, trả lời chat |

### 1.2. Công nghệ

| Thành phần | Công nghệ | Dùng để làm gì |
|---|---|---|
| Ngôn ngữ, giao diện | Java 11, XML, ViewBinding, Material Components | Viết màn hình và xử lý sự kiện |
| Kiến trúc | MVVM, Repository, LiveData, ViewModel | Tách giao diện khỏi xử lý dữ liệu |
| Dữ liệu trên máy | SQLite qua `SQLiteOpenHelper` | Nguồn dữ liệu chính mà giao diện đọc |
| Dữ liệu trên mây | Firebase Authentication, Cloud Firestore | Đăng nhập, đồng bộ sách/đơn/người dùng, chat |
| Ảnh | Glide | Tải ảnh bìa và ảnh mã VietQR từ URL |
| Biểu đồ | MPAndroidChart | Biểu đồ cột và tròn ở trang Admin |
| Quét mã | ZXing Android Embedded | Quét mã vạch hoặc QR |

Ứng dụng hỗ trợ từ Android 8.0 (API 26), nhắm tới Android 14 (API 34). Thư viện Firebase Storage có khai báo trong Gradle nhưng code chưa dùng; ảnh sách được lưu dưới dạng URL.

### 1.3. Đoạn mở đầu khi trình bày (khoảng 1 phút)

> "Đề tài của em là ứng dụng bán sách BookStore trên Android, viết bằng Java. Ứng dụng có hai vai trò: khách hàng mua sách và quản trị viên vận hành cửa hàng. Em tổ chức code theo mô hình MVVM kết hợp Repository: Activity và Fragment chỉ hiển thị, ViewModel làm cầu nối, còn Repository quyết định đọc ghi dữ liệu ở đâu. Dữ liệu được lưu ở SQLite trên máy để hiển thị nhanh và xem được khi mất mạng, đồng thời sách, danh mục, đơn hàng và người dùng được đồng bộ với Cloud Firestore. Riêng chat chạy trực tiếp trên Firestore để có thời gian thực. Điểm nổi bật là phần gợi ý sách, dựa trên lịch sử mua, danh sách yêu thích và đánh giá của từng người."

## 2. Kiến trúc

### 2.1. Các tầng

```mermaid
flowchart TD
    V["View: Activity, Fragment, Adapter"] -->|gọi hàm| VM["ViewModel"]
    VM -->|gọi hàm| R["Repository"]
    R --> DB[("SQLite: DatabaseHelper")]
    R --> FS[("Firebase Auth và Firestore")]
    R -->|"LiveData&lt;Resource&gt;"| VM
    VM -->|LiveData| V
```

| Tầng | Package | Số lượng | Nhiệm vụ |
|---|---|---|---|
| View | gốc (`*Activity`, `*Fragment`), `adapters` | 27 Activity, 5 Fragment, 13 Adapter | Hiển thị, nhận thao tác, kiểm tra ô nhập, chuyển màn hình |
| ViewModel | `viewmodels` | 15 | Nhận lời gọi từ View và chuyển cho Repository; hầu hết rất mỏng |
| Repository | `repositories` | 9 | Chạy nền, đọc ghi SQLite, đồng bộ Firestore, đóng gói kết quả |
| Dữ liệu trên máy | `database` | 1 (`DatabaseHelper`) | Tạo bảng, truy vấn SQL, dữ liệu mẫu |
| Model | `models` | 10 | Các đối tượng như `Book`, `Order`, `User` |
| Gợi ý | `recommendation` | 1 (`RecommenderEngine`) | Tính điểm gợi ý sách |
| Hỗ trợ | `utils`, `data/utils` | 5 | Phiên đăng nhập, thông báo, luồng nền, trạng thái kết quả |

### 2.2. Một lời gọi đi qua các tầng như thế nào

Lấy ví dụ trang chủ tải danh sách sách:

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `loadBooks()` tại [`HomeFragment.java:139`](../app/src/main/java/com/example/book_selling_app/HomeFragment.java#L139) | Fragment gọi ViewModel và đăng ký `observe` |
| 2 | `getFeaturedBooks()` tại [`HomeViewModel.java:28`](../app/src/main/java/com/example/book_selling_app/viewmodels/HomeViewModel.java#L28) | ViewModel gọi Repository |
| 3 | `getFeaturedBooks()` tại [`BookRepository.java:57`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L57) | Phát trạng thái `LOADING`, sau đó chạy trên luồng nền |
| 4 | `getAllBooks()` tại [`DatabaseHelper.java:816`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L816) | Đọc bảng `books` trong SQLite, trả kết quả lần 1 |
| 5 | `fetchBooksFromFirestore()` tại [`BookRepository.java:208`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L208) | Tải collection `books` trên Firestore, ghi đè vào SQLite, đọc lại và trả kết quả lần 2 |
| 6 | `handleBooksResult()` tại [`HomeFragment.java:149`](../app/src/main/java/com/example/book_selling_app/HomeFragment.java#L149) | Giao diện tự cập nhật mỗi lần có kết quả |

Vì vậy giao diện hiện dữ liệu có sẵn trên máy trước, rồi làm mới khi có dữ liệu từ mạng. Nếu mất mạng, người dùng vẫn thấy kết quả lần 1.

### 2.3. Bốn lớp cần hiểu rõ

**`Resource<T>`** ([`Resource.java:6`](../app/src/main/java/com/example/book_selling_app/data/utils/Resource.java#L6)) bọc kết quả kèm trạng thái `LOADING`, `SUCCESS` hoặc `ERROR`, để giao diện biết khi nào hiện chờ, hiện dữ liệu hoặc báo lỗi.

**`AppExecutors`** ([`AppExecutors.java:11`](../app/src/main/java/com/example/book_selling_app/data/utils/AppExecutors.java#L11)) là singleton giữ một nhóm 3 luồng nền (`diskIO`). Android không nên truy vấn cơ sở dữ liệu trên luồng giao diện vì sẽ làm đơ màn hình, nên Repository chạy SQL ở đây và trả kết quả bằng `postValue()`.

**`LiveData`** giữ dữ liệu và báo cho giao diện khi có thay đổi. Nó gắn với vòng đời nên không cập nhật màn hình đã bị hủy.

**`SessionManager`** ([`SessionManager.java:6`](../app/src/main/java/com/example/book_selling_app/utils/SessionManager.java#L6)) lưu phiên đăng nhập trong SharedPreferences. Hầu hết màn hình lấy `userId` và `role` từ đây.

Khuôn mẫu lặp lại trong hầu hết hàm Repository:

```java
MutableLiveData<Resource<T>> result = new MutableLiveData<>();
result.setValue(Resource.loading());          // báo đang tải
appExecutors.diskIO().execute(() -> {         // chuyển sang luồng nền
    try {
        T data = dbHelper.truyVan();          // đọc SQLite
        result.postValue(Resource.success(data));
    } catch (Exception e) {
        result.postValue(Resource.error(e.getMessage(), null));
    }
});
return result;                                // View observe đối tượng này
```

### 2.4. Vì sao chọn MVVM

- Activity không chứa SQL nên ngắn hơn và dễ sửa giao diện.
- Nhiều màn hình dùng chung một Repository, ví dụ giỏ hàng và thanh toán cùng dùng `CartRepository`.
- ViewModel tồn tại qua việc xoay màn hình; LiveData tránh cập nhật màn hình đã đóng.
- Muốn đổi nguồn dữ liệu thì chủ yếu sửa ở Repository.

Có một ngoại lệ: `ForgotPasswordActivity` gọi thẳng `DatabaseHelper`, không qua ViewModel và Repository ([`ForgotPasswordActivity.java:34`](../app/src/main/java/com/example/book_selling_app/ForgotPasswordActivity.java#L34)).

## 3. Dữ liệu được lưu ở đâu

### 3.1. Bảng tổng hợp

| Dữ liệu | SQLite | Firestore | Cách đồng bộ |
|---|---|---|---|
| Sách, danh mục | Có | Có | Đọc máy trước rồi tải mây về; ghi máy trước rồi đẩy lên mây |
| Đơn hàng và sách trong đơn | Có | Có | Như trên; sách trong đơn là mảng `items` nằm trong document của đơn |
| Người dùng | Có | Có | Khớp giữa hai nơi bằng email |
| Giỏ hàng | Có | Không | Chỉ trên máy |
| Yêu thích | Có | Không | Chỉ trên máy |
| Đánh giá | Có | Không | Chỉ trên máy |
| Sổ địa chỉ | Có | Không | Chỉ trên máy |
| Tin nhắn chat | Không | Có | Lắng nghe trực tiếp, thời gian thực |
| Phiên đăng nhập, chế độ tối | Không | Không | SharedPreferences |
| Mật khẩu | Có (dạng văn bản thô) | Không | Firebase Authentication giữ bản riêng |

Hệ quả: đổi sang điện thoại khác thì giỏ hàng, yêu thích, đánh giá và địa chỉ không đi theo.

### 3.2. SQLite

File cơ sở dữ liệu là `bookstore.db`, phiên bản 4, khai báo tại [`DatabaseHelper.java:25`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L25). Chín bảng được tạo trong `onCreate()` tại [`DatabaseHelper.java:118`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L118).

```mermaid
erDiagram
    users ||--o{ orders : "đặt"
    users ||--o{ cart : "có"
    users ||--o{ favorites : "thích"
    users ||--o{ reviews : "viết"
    users ||--o{ addresses : "lưu"
    categories ||--o{ books : "chứa"
    orders ||--|{ order_items : "gồm"
    books ||--o{ order_items : "nằm trong"
    books ||--o{ cart : "nằm trong"
    books ||--o{ favorites : "được thích"
    books ||--o{ reviews : "được đánh giá"
```

| Bảng | Cột | Ghi chú |
|---|---|---|
| `users` | `id`, `full_name`, `email`, `phone`, `address`, `password`, `role`, `is_active` | `email` là duy nhất; `role` là `USER` hoặc `ADMIN` |
| `categories` | `id`, `name` | `name` là duy nhất |
| `books` | `id`, `category_id`, `title`, `author`, `price`, `original_price`, `discount`, `rating`, `review_count`, `image_url`, `description`, `stock`, `is_active` | `category_id` trỏ tới `categories`; `stock` là tồn kho |
| `cart` | `id`, `user_id`, `book_id`, `quantity` | Mỗi dòng là một đầu sách trong giỏ |
| `orders` | `id`, `user_id`, `order_date`, `status`, `total_amount`, `shipping_address`, `payment_method` | Địa chỉ lưu dạng chữ, gồm cả tên và số điện thoại |
| `order_items` | `id`, `order_id`, `book_id`, `quantity`, `price` | `price` là giá lúc đặt |
| `reviews` | `id`, `user_id`, `book_id`, `rating`, `comment`, `review_date` | |
| `favorites` | `id`, `user_id`, `book_id`, `created_at` | Cặp (`user_id`, `book_id`) là duy nhất |
| `addresses` | `id`, `user_id`, `recipient_name`, `phone`, `street_address`, `label`, `is_default` | Mỗi người có một địa chỉ mặc định |

Ba điểm hay được hỏi:

- **Vì sao tách `orders` và `order_items`?** Một đơn có nhiều sách, một sách nằm trong nhiều đơn. Đây là quan hệ nhiều-nhiều nên cần bảng trung gian.
- **Vì sao lưu `price` trong `order_items`?** Để đơn cũ giữ đúng giá lúc mua, dù sau này Admin đổi giá sách.
- **Khóa ngoại có được kiểm tra không?** Bảng có khai báo `FOREIGN KEY`, nhưng code không bật `setForeignKeyConstraintsEnabled(true)`, nên SQLite trên Android không tự chặn dữ liệu sai quan hệ.

**Dữ liệu mẫu.** `ensureRichSampleData()` tại [`DatabaseHelper.java:398`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L398) thêm tài khoản mẫu, danh mục, 36 đầu sách, đánh giá, yêu thích và 5 đơn hàng. Hàm này chạy khi tạo cơ sở dữ liệu và mỗi lần mở, qua `onOpen()` tại [`DatabaseHelper.java:1477`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1477).

### 3.3. Cloud Firestore

| Đường dẫn | Khóa document | Trường chính |
|---|---|---|
| `users/{uid}` | UID của Firebase | `uid`, `fullName`, `email`, `phone`, `address`, `role`, `isActive`, `createdAt` |
| `books/{id}` | ID sách trong SQLite | `id`, `categoryId`, `title`, `author`, `price`, `originalPrice`, `discount`, `rating`, `reviewsCount`, `image`, `description`, `stock`, `isActive` |
| `categories/{id}` | ID danh mục trong SQLite | `id`, `name` |
| `orders/{id}` | ID đơn trong SQLite | `id`, `userId`, `orderDate`, `status`, `total`, `shippingAddress`, `paymentMethod`, `items[]` |
| `chats/{channelId}` | ID khách hàng | `channelId`, `userId`, `userName`, `userEmail`, `lastMessage`, `lastTimestamp`, `unreadAdmin`, `unreadUser` |
| `chats/{channelId}/messages/{id}` | Tự sinh | `id`, `senderId`, `senderName`, `senderRole`, `message`, `imageUrl`, `timestamp`, `read` |

Không có đoạn code nào đẩy 36 sách mẫu lên Firestore. Sách chỉ lên mây khi Admin thêm mới trong ứng dụng.

### 3.4. SharedPreferences

File `BookStoreSession` giữ `isLoggedIn`, `userId`, `userName`, `userEmail`, `userRole` và `isDarkMode`. Khi đăng xuất, `logout()` tại [`SessionManager.java:67`](../app/src/main/java/com/example/book_selling_app/utils/SessionManager.java#L67) xóa toàn bộ, kể cả cài đặt chế độ tối.

## 4. Các luồng chạy của code

### 4.1. Mở ứng dụng và điều hướng

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `onCreate()` tại [`SplashActivity.java:16`](../app/src/main/java/com/example/book_selling_app/SplashActivity.java#L16) | Đọc chế độ tối và áp dụng trước khi vẽ giao diện |
| 2 | `postDelayed()` tại [`SplashActivity.java:25`](../app/src/main/java/com/example/book_selling_app/SplashActivity.java#L25) | Chờ 1,8 giây rồi kiểm tra phiên đăng nhập |
| 3 | `isLoggedIn()` tại [`SessionManager.java:33`](../app/src/main/java/com/example/book_selling_app/utils/SessionManager.java#L33) | Chưa đăng nhập thì mở `LoginActivity`; Admin vào `AdminDashboardActivity`; khách vào `MainActivity` |
| 4 | `onCreate()` tại [`MainActivity.java:17`](../app/src/main/java/com/example/book_selling_app/MainActivity.java#L17) | Mở `HomeFragment` và gắn thanh điều hướng 5 tab |
| 5 | `replaceFragment()` tại [`MainActivity.java:83`](../app/src/main/java/com/example/book_selling_app/MainActivity.java#L83) | Bấm tab nào thì thay Fragment tương ứng |

Năm tab là Trang chủ, Danh mục, Giỏ hàng, Đơn hàng và Tài khoản.

### 4.2. Đăng ký

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `handleRegister()` tại [`RegisterActivity.java:31`](../app/src/main/java/com/example/book_selling_app/RegisterActivity.java#L31) | Kiểm tra họ tên, email, số điện thoại, mật khẩu từ 6 ký tự và khớp xác nhận |
| 2 | `register()` tại [`AuthRepository.java:162`](../app/src/main/java/com/example/book_selling_app/repositories/AuthRepository.java#L162) | Tạo tài khoản bằng `createUserWithEmailAndPassword` |
| 3 | Cùng hàm | Thành công: ghi hồ sơ vào `users/{uid}` với `role = USER` |
| 4 | `registerUser()` tại [`DatabaseHelper.java:1251`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1251) | Thêm dòng vào bảng `users` |
| 5 | `RegisterActivity` | Báo thành công và quay về màn hình đăng nhập |

Đăng ký cần có mạng vì bước 2 phải thành công trước.

### 4.3. Đăng nhập

```mermaid
sequenceDiagram
    actor U as Người dùng
    participant L as LoginActivity
    participant R as AuthRepository
    participant F as Firebase
    participant S as SQLite
    U->>L: Nhập email, mật khẩu
    L->>R: login()
    R->>F: signInWithEmailAndPassword
    alt Firebase thành công
        F-->>R: UID
        R->>F: Đọc users/{uid}
        R->>S: Thêm hoặc cập nhật user theo email
    else Firebase thất bại
        R->>S: loginUser(email, password)
        R->>F: Đăng ký tài khoản này lên Firebase (chạy nền)
    end
    R->>R: Lưu phiên vào SessionManager
    R-->>L: Resource.success(user)
    L->>U: Mở trang Admin hoặc trang khách
```

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `handleLogin()` tại [`LoginActivity.java:63`](../app/src/main/java/com/example/book_selling_app/LoginActivity.java#L63) | Kiểm tra ô trống rồi gọi ViewModel |
| 2 | `login()` tại [`AuthRepository.java:37`](../app/src/main/java/com/example/book_selling_app/repositories/AuthRepository.java#L37) | Thử đăng nhập bằng Firebase trước |
| 3a | Firebase đúng | Đọc hồ sơ `users/{uid}`; nếu `isActive = false` thì đăng xuất và báo tài khoản bị khóa |
| 3b | `insertOrUpdateUserFromFirebase()` tại [`DatabaseHelper.java:1229`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1229) | Chép hồ sơ về SQLite và lấy ID số của máy |
| 4 | `loginUser()` tại [`DatabaseHelper.java:1179`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1179) | Firebase sai hoặc mất mạng: so email và mật khẩu trong SQLite |
| 5 | `createLoginSession()` tại [`SessionManager.java:24`](../app/src/main/java/com/example/book_selling_app/utils/SessionManager.java#L24) | Lưu ID, tên, email, vai trò |
| 6 | [`LoginActivity.java:93`](../app/src/main/java/com/example/book_selling_app/LoginActivity.java#L93) | Vai trò `ADMIN` mở trang quản trị, còn lại mở trang chủ |

Cách này giúp tài khoản mẫu có sẵn trong SQLite đăng nhập được ngay, kể cả khi chưa có trên Firebase. Nút đăng nhập Google và Facebook hiện chỉ hiện thông báo, chưa có chức năng.

### 4.4. Quên mật khẩu, đổi mật khẩu, sửa hồ sơ, đăng xuất

| Chức năng | Code | Việc xảy ra |
|---|---|---|
| Quên mật khẩu | `resetPassword()` tại [`DatabaseHelper.java:1171`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1171) | Đặt mật khẩu trong SQLite về `123456`; không gửi email và không đổi trên Firebase |
| Đổi mật khẩu | `changePassword()` tại [`AuthRepository.java:244`](../app/src/main/java/com/example/book_selling_app/repositories/AuthRepository.java#L244) | Kiểm tra mật khẩu cũ trong SQLite, cập nhật, rồi gọi `updatePassword` của Firebase nếu đang đăng nhập Firebase |
| Sửa hồ sơ | `updateProfile()` tại [`AuthRepository.java:212`](../app/src/main/java/com/example/book_selling_app/repositories/AuthRepository.java#L212) | Cập nhật bảng `users`, tên trong phiên, rồi `users/{uid}` |
| Đăng xuất | `showLogoutDialog()` tại [`ProfileFragment.java:115`](../app/src/main/java/com/example/book_selling_app/ProfileFragment.java#L115) | Xóa phiên và mở `LoginActivity`, xóa các màn hình trước đó |

### 4.5. Trang chủ và danh mục

- `HomeFragment` tải ba phần: danh mục (`observeCategories()` tại [`HomeFragment.java:115`](../app/src/main/java/com/example/book_selling_app/HomeFragment.java#L115)), sách (`loadBooks()` tại [`HomeFragment.java:139`](../app/src/main/java/com/example/book_selling_app/HomeFragment.java#L139)) và gợi ý (`loadPersonalizedRecommendations()` tại [`HomeFragment.java:200`](../app/src/main/java/com/example/book_selling_app/HomeFragment.java#L200)).
- Phần gợi ý được tải lại mỗi khi quay về trang chủ, nên thay đổi sau khi mua hoặc yêu thích được phản ánh ngay.
- Ở tab Danh mục, bấm một thể loại sẽ gọi `navigateToCategory()` tại [`MainActivity.java:78`](../app/src/main/java/com/example/book_selling_app/MainActivity.java#L78), chuyển về trang chủ và lọc theo thể loại đó.

### 4.6. Tìm kiếm, lọc và quét mã

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `onTextChanged()` tại [`SearchActivity.java:87`](../app/src/main/java/com/example/book_selling_app/SearchActivity.java#L87) | Mỗi lần gõ một ký tự là tìm lại |
| 2 | `showFilterBottomSheet()` tại [`SearchActivity.java:106`](../app/src/main/java/com/example/book_selling_app/SearchActivity.java#L106) | Chọn khoảng giá (dưới 100k, 100k–200k, trên 200k) và cách sắp xếp |
| 3 | `searchBooks()` tại [`SearchActivity.java:189`](../app/src/main/java/com/example/book_selling_app/SearchActivity.java#L189) | Gửi từ khóa, giá, sắp xếp xuống Repository |
| 4 | `searchBooks()` tại [`DatabaseHelper.java:878`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L878) | Ghép câu SQL theo điều kiện có giá trị |

```java
if (keyword != null && !keyword.trim().isEmpty()) {
    query.append(" AND (b.title LIKE ? OR b.author LIKE ?)");
    args.add("%" + keyword.trim() + "%");
    args.add("%" + keyword.trim() + "%");
}
```

Dùng dấu `?` thay vì nối chuỗi giúp chống SQL injection. Tìm kiếm chỉ đọc SQLite, không gọi mạng.

Quét mã dùng ZXing: `launchBarcodeScanner()` tại [`SearchActivity.java:181`](../app/src/main/java/com/example/book_selling_app/SearchActivity.java#L181) mở camera, kết quả được điền vào ô tìm kiếm. Bảng `books` không có cột ISBN, nên quét mã vạch ISBN thật thường không ra kết quả; mã QR chứa tên sách hoặc tác giả thì tìm được.

### 4.7. Chi tiết sách, đọc thử, yêu thích, đánh giá

`BookDetailActivity` nhận đối tượng `Book` qua Intent, nên `Book` phải cài `Serializable`.

| Chức năng | Code | Dữ liệu |
|---|---|---|
| Sách cùng tác giả | `loadAuthorBooks()` tại [`BookDetailActivity.java:222`](../app/src/main/java/com/example/book_selling_app/BookDetailActivity.java#L222) | Đọc `books` |
| Sách mua kèm | `loadAlsoBoughtBooks()` tại [`BookDetailActivity.java:177`](../app/src/main/java/com/example/book_selling_app/BookDetailActivity.java#L177) | Đọc `order_items`, `books` |
| Yêu thích | `toggleFavorite()` tại [`DatabaseHelper.java:1513`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1513) | Có thì xóa, chưa có thì thêm vào `favorites` |
| Đọc thử | `displayBookInfo()` tại [`BookReaderActivity.java:43`](../app/src/main/java/com/example/book_selling_app/BookReaderActivity.java#L43) | Không đọc dữ liệu mới; ghép mô tả sách với đoạn văn mẫu chung |
| Gửi đánh giá | `insertReview()` tại [`DatabaseHelper.java:1268`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1268) | Thêm vào `reviews` |
| Tính lại điểm sao | `updateBookRatingAndCount()` tại [`DatabaseHelper.java:1284`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1284) | Lấy `AVG` và `COUNT` từ `reviews`, ghi vào `books` |

Màn hình đọc thử cho đổi cỡ chữ từ 12sp đến 26sp và ba nền Sáng, Sepia, Tối. Nút mua trong màn hình này chỉ đóng lại để quay về trang chi tiết.

### 4.8. Giỏ hàng

| Thao tác | Code | Việc xảy ra trong bảng `cart` |
|---|---|---|
| Thêm | `addToCart()` tại [`CartRepository.java:71`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L71) | Sách đã có thì cộng số lượng, chưa có thì thêm dòng |
| Xem | `getCartItems()` tại [`CartRepository.java:30`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L30) | `INNER JOIN` với `books` để lấy tên, giá, ảnh hiện tại |
| Đổi số lượng | `updateQuantity()` tại [`CartRepository.java:108`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L108) | Cập nhật `quantity` |
| Xóa một sách | `removeFromCart()` tại [`CartRepository.java:127`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L127) | Xóa dòng |
| Xóa hết | `clearCart()` tại [`CartRepository.java:144`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L144) | Xóa theo `user_id` |

Nút "Mua ngay" cũng thêm vào giỏ rồi mở thẳng thanh toán (`addToCart()` tại [`BookDetailActivity.java:316`](../app/src/main/java/com/example/book_selling_app/BookDetailActivity.java#L316)). Vì vậy đơn sẽ gồm cả những sách đã có trong giỏ từ trước.

### 4.9. Thanh toán và đặt hàng

Đây là luồng quan trọng nhất, nên học kỹ.

```mermaid
sequenceDiagram
    actor U as Khách
    participant C as CheckoutActivity
    participant R as OrderRepository
    participant S as SQLite
    participant F as Firestore
    U->>C: Chọn địa chỉ, voucher, cách trả tiền
    U->>C: Bấm Đặt hàng
    C->>C: Kiểm tra tên, SĐT, địa chỉ
    opt Chuyển khoản
        C->>U: Hiện mã VietQR
        U->>C: Bấm đã chuyển khoản
    end
    C->>R: createOrder()
    R->>S: beginTransaction
    R->>S: Thêm orders
    loop Từng sách trong giỏ
        R->>S: Kiểm tra và trừ tồn kho
        R->>S: Thêm order_items
    end
    R->>S: Xóa giỏ, setTransactionSuccessful
    R->>F: Ghi orders/{id} kèm items
    R->>S: endTransaction
    R-->>C: success(orderId)
    C->>U: Mở OrderSuccessActivity
```

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `loadDefaultAddress()` tại [`CheckoutActivity.java:75`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L75) | Điền sẵn địa chỉ mặc định |
| 2 | `calculateTotal()` tại [`CheckoutActivity.java:99`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L99) | Cộng tiền các sách trong giỏ |
| 3 | `applyVoucher()` tại [`CheckoutActivity.java:112`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L112) | Tính giảm giá theo mã |
| 4 | `placeOrder()` tại [`CheckoutActivity.java:210`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L210) | Kiểm tra ô nhập; COD thì tạo đơn ngay, chuyển khoản thì hiện QR |
| 5 | `showQrPaymentDialog()` tại [`CheckoutActivity.java:247`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L247) | Tạo URL ảnh từ `img.vietqr.io` với số tiền và nội dung chuyển khoản |
| 6 | `createOrder()` tại [`OrderRepository.java:40`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L40) | Chạy transaction |
| 7 | [`OrderRepository.java:80`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L80) | Tồn kho không đủ thì ném lỗi, toàn bộ thay đổi bị hủy |
| 8 | [`OrderRepository.java:109`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L109) | `setTransactionSuccessful()` đánh dấu thành công |
| 9 | [`OrderRepository.java:122`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L122) | Ghi đơn lên Firestore |

**Vì sao cần transaction?** Đặt hàng gồm bốn việc: tạo đơn, trừ kho, thêm sách vào đơn và xóa giỏ. Nếu lỗi giữa chừng mà không có transaction, có thể xảy ra tình trạng đã trừ kho nhưng không có đơn. Transaction bảo đảm hoặc làm hết, hoặc không làm gì.

**Voucher theo code đang chạy:**

| Mã | Mức giảm | Điều kiện |
|---|---|---|
| `GIAM10` | 10% | Không có |
| `GIAM30K` | 30.000 đ | Từ 100.000 đ |
| `BOOKLOVER` | 20.000 đ | Không có |
| `WELCOME50` | 50.000 đ | Từ 200.000 đ |

Bảng này khác với README và nhãn trên màn hình chọn voucher, xem mục 6.3.

### 4.10. Theo dõi và hủy đơn

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `getUserOrders()` tại [`OrderRepository.java:138`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L138) | Trả đơn trong SQLite, rồi đồng bộ từ Firestore |
| 2 | `syncOrderDocToSqlite()` tại [`OrderRepository.java:213`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L213) | Chuyển document thành dòng trong `orders` và `order_items` |
| 3 | `updateStatusUI()` tại [`OrderDetailActivity.java:75`](../app/src/main/java/com/example/book_selling_app/OrderDetailActivity.java#L75) | Hiện nhãn, thanh tiến trình 4 bước và nút phù hợp trạng thái |
| 4 | `cancelOrder()` tại [`OrderRepository.java:271`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L271) | Gọi SQLite rồi cập nhật `status` trên Firestore |
| 5 | `cancelOrder()` tại [`DatabaseHelper.java:1079`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1079) | Trong một transaction: cộng lại tồn kho, đổi trạng thái sang `CANCELLED` |

Nếu đơn đã hủy từ trước, hàm ở bước 5 dừng sớm để không cộng kho hai lần.

`shareOrderInvoice()` tại [`OrderDetailActivity.java:220`](../app/src/main/java/com/example/book_selling_app/OrderDetailActivity.java#L220) tạo hóa đơn dạng chữ và chia sẻ bằng `Intent.ACTION_SEND`. Hóa đơn có mã đơn, ngày, địa chỉ, tổng tiền, nhưng không liệt kê từng sách.

### 4.11. Sổ địa chỉ

`AddressRepository` chỉ làm việc với bảng `addresses`. Quy tắc nằm trong `DatabaseHelper`:

- Địa chỉ đầu tiên tự thành mặc định (`insertAddress()` tại [`DatabaseHelper.java:1569`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1569)).
- Đặt một địa chỉ làm mặc định thì các địa chỉ khác bị bỏ mặc định.
- Xóa địa chỉ mặc định thì địa chỉ mới nhất còn lại lên thay (`deleteAddress()` tại [`DatabaseHelper.java:1620`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1620)).

### 4.12. Chat thời gian thực

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `initIntentData()` tại [`ChatActivity.java:60`](../app/src/main/java/com/example/book_selling_app/ChatActivity.java#L60) | Khách dùng chính `userId` làm mã kênh; Admin nhận mã kênh từ danh sách |
| 2 | `listenMessages()` tại [`ChatRepository.java:102`](../app/src/main/java/com/example/book_selling_app/repositories/ChatRepository.java#L102) | Đăng ký `addSnapshotListener`, sắp theo `timestamp` |
| 3 | `sendMessage()` tại [`ChatRepository.java:44`](../app/src/main/java/com/example/book_selling_app/repositories/ChatRepository.java#L44) | Ghi tin nhắn, cập nhật tin cuối và tăng số chưa đọc của bên nhận |
| 4 | `markMessagesAsRead()` tại [`ChatRepository.java:173`](../app/src/main/java/com/example/book_selling_app/repositories/ChatRepository.java#L173) | Đưa số chưa đọc về 0 |
| 5 | `onDestroy()` tại [`ChatActivity.java:189`](../app/src/main/java/com/example/book_selling_app/ChatActivity.java#L189) | Gỡ listener để không tốn tài nguyên |

Khi có tin mới, Firestore tự đẩy về thiết bị đang mở màn hình chat; app không cần hỏi lại liên tục. Thông báo tin nhắn chỉ xuất hiện khi màn hình chat hoặc danh sách chat còn tồn tại.

### 4.13. Admin: thống kê

`loadDashboardStats()` tại [`AdminDashboardActivity.java:55`](../app/src/main/java/com/example/book_selling_app/AdminDashboardActivity.java#L55) gọi `getAdminStats()` tại [`DatabaseHelper.java:728`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L728).

| Chỉ số | Cách tính |
|---|---|
| Doanh thu | Tổng `total_amount` của đơn `DELIVERED` |
| Tổng đơn | Đếm toàn bộ `orders` |
| Đơn chờ | Đếm đơn có trạng thái đúng bằng `PENDING` |
| Sách, người dùng | Đếm `books`; đếm `users` có vai trò `USER` |
| Biểu đồ tròn | Số sách theo từng danh mục |
| Biểu đồ cột | Tổng tiền theo ngày, tối đa 7 nhóm |

Biểu đồ cột cộng tất cả đơn, kể cả đơn chờ và đơn hủy, nên tổng không khớp với ô doanh thu. Nếu chưa có đơn nào, biểu đồ hiện số liệu mẫu cố định trong code ([`DatabaseHelper.java:799`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L799)).

### 4.14. Admin: sách và danh mục

| Chức năng | Code | Việc xảy ra |
|---|---|---|
| Thêm, sửa sách | `handleSaveBook()` tại [`AdminAddEditBookActivity.java:97`](../app/src/main/java/com/example/book_selling_app/AdminAddEditBookActivity.java#L97) | Bắt buộc có tên, tác giả, giá; có `BOOK_EXTRA` là sửa, không có là thêm |
| Thêm sách | `insertBook()` tại [`BookRepository.java:115`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L115) | Ghi SQLite lấy ID, rồi tạo `books/{id}` |
| Sửa sách | `updateBook()` tại [`BookRepository.java:153`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L153) | Cập nhật SQLite, rồi `update` trên Firestore |
| Xóa sách | `deleteBook()` tại [`BookRepository.java:187`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L187) | Xóa hẳn khỏi SQLite và Firestore |
| Xóa danh mục | `deleteCategory()` tại [`CategoryRepository.java:122`](../app/src/main/java/com/example/book_selling_app/repositories/CategoryRepository.java#L122) | Từ chối nếu danh mục còn sách |

Lệnh `update` của Firestore chỉ thành công khi document đã tồn tại. Sách mẫu không được đẩy lên lúc khởi tạo, nên nếu document chưa có thì sửa sách mẫu chỉ có hiệu lực trên máy và app không báo lỗi.

### 4.15. Admin: duyệt đơn

```mermaid
sequenceDiagram
    actor A as Admin
    participant D as AdminOrderDetailActivity
    participant R as OrderRepository
    participant S as SQLite
    participant F as Firestore
    A->>D: Bấm nút chuyển trạng thái
    D->>D: Xác định trạng thái kế tiếp
    D->>R: updateOrderStatus()
    R->>S: UPDATE orders.status
    R->>F: Cập nhật status của orders/{id}
    R-->>D: success
    D->>D: Vẽ lại tiến trình, hiện thông báo trên máy này
```

| Bước | Code | Việc xảy ra |
|---|---|---|
| 1 | `getAllOrdersForAdmin()` tại [`OrderRepository.java:308`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L308) | Đọc đơn theo tab lọc, rồi đồng bộ từ Firestore |
| 2 | [`AdminOrderDetailActivity.java:197`](../app/src/main/java/com/example/book_selling_app/AdminOrderDetailActivity.java#L197) | Chọn bước kế tiếp: chờ → `CONFIRMED` → `SHIPPING` → `DELIVERED` |
| 3 | `updateOrderStatus()` tại [`OrderRepository.java:338`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L338) | Cập nhật SQLite rồi Firestore |
| 4 | `updateOrderStatus()` tại [`DatabaseHelper.java:1069`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1069) | Nếu là hủy thì chuyển sang `cancelOrder()` để hoàn kho |
| 5 | `showOrderStatusNotification()` tại [`OrderNotificationHelper.java:45`](../app/src/main/java/com/example/book_selling_app/utils/OrderNotificationHelper.java#L45) | Hiện thông báo trên chính máy đang thao tác |

Khách thấy trạng thái mới khi mở lại danh sách đơn, vì lúc đó app tải lại từ Firestore.

### 4.16. Admin: người dùng

`toggleUserStatus()` tại [`AdminRepository.java:87`](../app/src/main/java/com/example/book_selling_app/repositories/AdminRepository.java#L87) đổi `is_active` trong SQLite, sau đó tìm document theo email trên Firestore để đổi `isActive`. Người bị khóa sẽ bị chặn ở lần đăng nhập sau; phiên đang mở không bị đăng xuất ngay. Màn hình ẩn nút khóa với chính tài khoản Admin đang dùng.

## 5. Hệ thống gợi ý sách

Toàn bộ thuật toán nằm trong `RecommenderEngine.java`, chạy trên máy và chỉ đọc SQLite. Kết quả không được lưu lại mà tính mới mỗi lần gọi.

### 5.1. Gợi ý cá nhân ở trang chủ

`getPersonalizedRecommendations()` tại [`RecommenderEngine.java:37`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L37) làm theo bốn bước.

**Bước 1. Xây hồ sơ sở thích.** Mỗi hành vi cộng điểm cho thể loại và tác giả của cuốn sách đó:

| Hành vi | Điểm cộng |
|---|---|
| Đã mua (đơn không bị hủy) | 3 |
| Yêu thích | 2 |
| Đánh giá từ 4 sao | Bằng số sao |

Đồng thời tính giá trung bình của các sách đã tương tác.

**Bước 2. Tính độ phù hợp nội dung** cho từng sách:

```text
điểm thể loại = điểm của thể loại / điểm thể loại cao nhất
điểm tác giả  = điểm của tác giả / điểm tác giả cao nhất
điểm giá      = max(0, 1 - |giá - giá TB| / max(giá TB, 150000))

độ phù hợp = 0.50 × thể loại + 0.35 × tác giả + 0.15 × giá
```

**Bước 3. Tính điểm xếp hạng:**

```text
điểm = 4.5 + (rating - 4.5) + 2 × độ phù hợp
nếu đã mua: điểm = điểm - 2
```

Hai số 4.5 triệt tiêu nhau, nên thực chất điểm bằng `rating + 2 × độ phù hợp`. Điểm này dùng để xếp hạng và có thể lớn hơn 5, không phải số sao dự đoán.

**Bước 4. Sắp xếp giảm dần**, lấy số lượng cần hiển thị và gắn lý do như "Cùng tác giả … bạn thích" hoặc "Đúng gu thể loại bạn thường đọc".

### 5.2. Ví dụ tính tay

Ví dụ minh họa với số liệu giả định. Một người dùng đã:

- mua sách A: thể loại Kinh tế, tác giả X, giá 100.000 đ
- yêu thích sách B: Kinh tế, tác giả Y, 140.000 đ
- đánh giá 4 sao sách C: Kỹ năng, tác giả Z, 90.000 đ

Hồ sơ sở thích:

- Thể loại: Kinh tế = 3 + 2 = 5, Kỹ năng = 4. Cao nhất là 5.
- Tác giả: X = 3, Y = 2, Z = 4. Cao nhất là 4.
- Giá trung bình: (100.000 + 140.000 + 90.000) / 3 = 110.000 đ.

| Sách ứng viên | Thể loại | Tác giả | Giá | Độ phù hợp | Điểm |
|---|---|---|---|---|---|
| D: Kinh tế, tác giả X, 105.000 đ, 4.8 sao | 1.00 | 0.75 | 0.967 | 0.9075 | 4.8 + 1.815 = **6.615** |
| E: Kỹ năng, tác giả khác, 200.000 đ, 4.9 sao | 0.80 | 0 | 0.400 | 0.4600 | 4.9 + 0.920 = **5.820** |
| A: đã mua, 4.9 sao | 1.00 | 0.75 | 0.933 | 0.9025 | 4.9 + 1.805 − 2 = **4.705** |

Kết quả xếp hạng là D, E, A. Sách đã mua bị trừ điểm nên xuống cuối, nhưng không bị loại hẳn.

### 5.3. "Độc giả mua sách này cũng mua"

`getBooksAlsoBought()` tại [`RecommenderEngine.java:192`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L192):

1. Tìm các đơn có chứa sách đang xem.
2. Đếm số lần những sách khác xuất hiện trong các đơn đó.
3. Nếu chưa đủ số lượng thì bổ sung sách cùng thể loại, sau đó là sách bất kỳ.

Đây là ý tưởng lọc cộng tác giữa các sản phẩm (item-item), dùng số lần xuất hiện chung làm độ tương đồng.

### 5.4. Người dùng mới (cold start)

Khi chưa có lịch sử, `getPopularAndTopRatedFallback()` tại [`RecommenderEngine.java:281`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L281) trả sách có điểm sao cao nhất; bằng nhau thì ưu tiên sách nhiều lượt đánh giá.

## 6. Hạn chế và cách trả lời

Nên chủ động thừa nhận khi được hỏi và nêu hướng sửa. Các mục được xếp theo khả năng bị hỏi.

### 6.1. Đơn mới không xuất hiện ở tab chờ duyệt

- **Hiện trạng:** `createOrder()` lưu trạng thái `"CHỜ XỬ LÝ"` ([`OrderRepository.java:54`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L54)), còn tab lọc của Admin gửi `"PENDING"` ([`AdminOrdersActivity.java:59`](../app/src/main/java/com/example/book_selling_app/AdminOrdersActivity.java#L59)) và thống kê cũng đếm `'PENDING'` ([`DatabaseHelper.java:747`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L747)). Đơn mới vẫn có ở tab "Tất cả" và vẫn duyệt được.
- **Trả lời:** "Em chưa thống nhất giá trị trạng thái giữa lúc ghi và lúc lọc. Màn hình chi tiết xử lý được cả hai dạng nên đơn vẫn duyệt bình thường, nhưng tab lọc và số đếm bị thiếu."
- **Hướng sửa:** chỉ lưu mã `PENDING`, dùng hằng số hoặc `enum`, và chỉ đổi sang tiếng Việt khi hiển thị.

### 6.2. Báo cáo ghi Cosine Similarity nhưng code không tính cosine

- **Hiện trạng:** README và báo cáo gợi ý nêu công thức cosine và độ lệch người dùng `b_x`. Code dùng tổng có trọng số đã chuẩn hóa ([`RecommenderEngine.java:154`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L154)) và không có `b_x`.
- **Trả lời:** "Cosine là nền lý thuyết của lọc theo nội dung. Bản cài đặt dùng tổng có trọng số của ba thuộc tính vì đơn giản, dễ giải thích lý do gợi ý và điều chỉnh được tầm quan trọng từng yếu tố."
- **Hướng sửa:** biểu diễn sách và người dùng thành vector rồi tính cosine đúng công thức; tính `b_x` từ điểm trung bình của người dùng.
- **Lưu ý:** không nên khẳng định code đang tính cosine, vì mở file ra là thấy ngay.

### 6.3. Voucher không khớp với README và giao diện

| Mã | README và giao diện ghi | Code thực hiện |
|---|---|---|
| `GIAM10` | 10%, từ 100.000 đ | 10%, không điều kiện |
| `GIAM30K` | 30.000 đ, từ 200.000 đ | 30.000 đ, từ 100.000 đ |
| `BOOKLOVER` | 15%, từ 150.000 đ | 20.000 đ, không điều kiện |
| `WELCOME50` | 50.000 đ, từ 300.000 đ | 50.000 đ, từ 200.000 đ |

- **Vị trí:** [`CheckoutActivity.java:130`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L130). Voucher viết cứng trong code, không giới hạn số lần dùng.
- **Hướng sửa:** tạo bảng hoặc collection `vouchers` gồm mã, loại giảm, điều kiện, hạn dùng; giao diện và phần tính tiền cùng đọc từ đó.

### 6.4. Bảo mật mật khẩu

- **Mật khẩu lưu dạng văn bản thô** trong bảng `users`.
- **Quên mật khẩu không xác minh chủ tài khoản:** ai biết email cũng đặt lại được về `123456` trên máy đó ([`ForgotPasswordActivity.java:34`](../app/src/main/java/com/example/book_selling_app/ForgotPasswordActivity.java#L34)).
- **Mật khẩu giữ chỗ:** tài khoản đồng bộ từ Firebase về máy được gán mật khẩu cố định `firebase_synced` ([`DatabaseHelper.java:1247`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1247)). Do có nhánh đăng nhập bằng SQLite, chuỗi này có thể dùng để đăng nhập tài khoản đó trên máy đã đồng bộ. Người dùng đó cũng không đổi được mật khẩu vì mật khẩu cũ không khớp.
- **Trả lời:** "SQLite giữ mật khẩu để tài khoản mẫu đăng nhập được khi không có mạng. Đây là lựa chọn cho bản demo, không phù hợp khi phát hành."
- **Hướng sửa:** chỉ để Firebase quản lý mật khẩu, dùng `sendPasswordResetEmail`, bỏ cột `password`; nếu cần đăng nhập ngoại tuyến thì lưu bản băm có salt.

### 6.5. Thanh toán VietQR không được xác minh

- **Hiện trạng:** app chỉ hiển thị ảnh QR. Khi khách bấm đã chuyển khoản, đơn được tạo ngay ([`CheckoutActivity.java:270`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L270)), không kiểm tra tiền đã về chưa.
- **Hướng sửa:** thêm trạng thái chờ thanh toán và tích hợp cổng thanh toán có webhook, xử lý phía server.

### 6.6. Đồng bộ giữa nhiều thiết bị

- **ID có thể trùng:** ID đơn do SQLite từng máy tự tăng và được dùng làm khóa Firestore. Hai máy cùng tạo đơn số 6 thì đơn sau ghi đè đơn trước.
- **`userId` cũng là ID của từng máy,** nên cùng một số có thể chỉ hai người khác nhau; mã kênh chat cũng bị ảnh hưởng.
- **Tồn kho không đẩy lên Firestore** khi đặt hoặc hủy đơn. Với sách có trên Firestore, lần đồng bộ sau có thể ghi đè tồn kho trên máy bằng số cũ.
- **Lỗi ghi Firestore không được xử lý:** code không kiểm tra kết quả ghi và không báo cho người dùng.
- **Hướng sửa:** dùng ID do Firestore sinh hoặc UUID, dùng UID của Firebase cho người dùng, và trừ kho bằng Firestore transaction.

### 6.7. Tải toàn bộ đơn hàng

`getUserOrders()` tải cả collection `orders` thay vì chỉ đơn của người dùng ([`OrderRepository.java:149`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L149)). Cách này tốn dữ liệu và làm lộ đơn của người khác xuống máy khách. Nên thêm `whereEqualTo` theo UID và viết Firestore Security Rules. Repo hiện không có file rules nên không thể biết cấu hình trên Firebase Console từ code.

### 6.8. Thông báo đơn hàng

- Thông báo hiện trên máy Admin thao tác, không gửi tới máy khách, vì app chưa dùng Firebase Cloud Messaging.
- App khai báo quyền `POST_NOTIFICATIONS` nhưng không xin quyền lúc chạy. Trên Android 13 trở lên, thông báo không hiện cho tới khi bật quyền trong Cài đặt.
- **Hướng sửa:** xin quyền khi chạy; dùng FCM kết hợp Cloud Functions để gửi khi trạng thái đơn thay đổi.

### 6.9. Dữ liệu mẫu và nâng cấp cơ sở dữ liệu

- Mỗi lần mở cơ sở dữ liệu, sách mẫu đã xóa được thêm lại; thể loại, tác giả, giá và giảm giá của sách mẫu bị đưa về ban đầu (`insertBookIfMissing()` tại [`DatabaseHelper.java:273`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L273)).
- `onUpgrade()` tại [`DatabaseHelper.java:1754`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1754) xóa hết bảng rồi tạo lại, làm mất giỏ hàng, yêu thích, đánh giá và địa chỉ.
- **Hướng sửa:** chỉ thêm dữ liệu mẫu một lần trong `onCreate`; viết migration bằng `ALTER TABLE` hoặc chuyển sang Room.

### 6.10. Các điểm nhỏ khác

| Điểm | Vị trí |
|---|---|
| Nút tăng số lượng trong giỏ không chặn theo tồn kho; chỉ báo lỗi khi đặt hàng | [`CartAdapter.java:64`](../app/src/main/java/com/example/book_selling_app/adapters/CartAdapter.java#L64) |
| Ai đăng nhập cũng đánh giá được, không cần đã mua, và có thể đánh giá nhiều lần | [`BookDetailActivity.java:261`](../app/src/main/java/com/example/book_selling_app/BookDetailActivity.java#L261) |
| Thứ tự bước duyệt đơn chỉ được kiểm soát ở giao diện, tầng dữ liệu không kiểm tra | [`DatabaseHelper.java:1069`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1069) |
| Sách mua kèm được đếm và sắp xếp bằng SQL nhưng đưa vào `HashMap`, nên có thể mất thứ tự; đơn đã hủy cũng được tính | [`RecommenderEngine.java:207`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L207) |
| Đọc thử dùng đoạn văn mẫu chung, không phải nội dung thật của sách | [`BookReaderActivity.java:43`](../app/src/main/java/com/example/book_selling_app/BookReaderActivity.java#L43) |
| Đăng xuất chỉ xóa phiên trên máy, không gọi `signOut` của Firebase | [`ProfileFragment.java:120`](../app/src/main/java/com/example/book_selling_app/ProfileFragment.java#L120) |
| Chưa có kiểm thử thật, mới có test mẫu do Android Studio sinh ra | [`ExampleUnitTest.java:13`](../app/src/test/java/com/example/book_selling_app/ExampleUnitTest.java#L13) |

## 7. Câu hỏi vấn đáp thường gặp

### 7.1. Tổng quan và kiến trúc

**1. MVVM là gì, dự án áp dụng ra sao?**
Model là dữ liệu, View là giao diện, ViewModel đứng giữa. Trong dự án, `HomeFragment` là View, `HomeViewModel` là ViewModel, còn `BookRepository` cùng `Book` thuộc phần Model.

**2. MVVM khác MVC thế nào?**
Trong MVC trên Android, Activity thường vừa hiển thị vừa điều khiển nên dễ phình to. Ở MVVM, ViewModel không giữ tham chiếu tới View; View tự quan sát dữ liệu qua LiveData.

**3. Repository để làm gì?**
Che giấu nguồn dữ liệu. ViewModel chỉ cần gọi `getAllBooks()`, không cần biết dữ liệu đến từ SQLite hay Firestore.

**4. Vì sao dùng `AndroidViewModel` thay vì `ViewModel`?**
Repository cần `Context` để mở SQLite. `AndroidViewModel` cung cấp `Application`, tồn tại suốt vòng đời app nên không gây rò rỉ Activity.

**5. LiveData có lợi gì?**
Tự báo cho giao diện khi dữ liệu đổi và tôn trọng vòng đời, không cập nhật màn hình đã hủy.

**6. `setValue` khác `postValue` thế nào?**
`setValue` phải gọi trên luồng chính. `postValue` gọi được từ luồng nền rồi chuyển về luồng chính. Repository dùng `setValue` cho `LOADING` và `postValue` cho kết quả.

**7. Vì sao phải có luồng nền?**
Truy vấn dữ liệu trên luồng giao diện làm đơ màn hình, lâu quá sẽ gây lỗi ANR. Dự án dùng `AppExecutors` với 3 luồng.

**8. ViewBinding là gì?**
Android sinh lớp binding từ XML, giúp truy cập view an toàn hơn `findViewById`. Fragment phải gán `binding = null` trong `onDestroyView()` để tránh rò rỉ bộ nhớ.

**9. Activity và Fragment khác nhau thế nào, dùng ở đâu?**
Activity là một màn hình độc lập; Fragment nằm trong Activity. Năm tab chính là Fragment trong `MainActivity`, còn chi tiết sách và thanh toán là Activity.

**10. Truyền dữ liệu giữa các màn hình bằng cách nào?**
Dùng `Intent.putExtra`. Đối tượng `Book` và `Order` cài `Serializable` để truyền được. Kết quả trả về dùng `ActivityResultLauncher`, ví dụ khi chọn địa chỉ.

### 7.2. Dữ liệu

**11. Vì sao dùng cả SQLite và Firestore?**
SQLite cho tốc độ và dùng được khi mất mạng; Firestore để chia sẻ dữ liệu giữa khách và Admin trên các máy khác nhau.

**12. Khi mất mạng app còn làm được gì?**
Xem sách, tìm kiếm, giỏ hàng, yêu thích, đánh giá và địa chỉ vẫn chạy vì dùng SQLite. Tài khoản có mật khẩu trong SQLite vẫn đăng nhập được. Đăng ký mới và chat cần mạng.

**13. Dữ liệu trên máy và trên mây khác nhau thì sao?**
Với sách, danh mục và đơn hàng, bản trên Firestore ghi đè bản trên máy khi đồng bộ (`CONFLICT_REPLACE`). Dự án chưa so thời gian cập nhật.

**14. Transaction dùng ở đâu, để làm gì?**
Ở tạo đơn ([`OrderRepository.java:46`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L46)) và hủy đơn ([`DatabaseHelper.java:1081`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1081)), để các thay đổi liên quan cùng thành công hoặc cùng bị hủy.

**15. Vì sao không dùng Room?**
`SQLiteOpenHelper` giúp thực hành SQL trực tiếp. Đổi lại phải tự viết ánh xạ và lỗi SQL chỉ lộ ra khi chạy. Room là hướng nâng cấp hợp lý.

**16. Chống SQL injection thế nào?**
Các truy vấn nhận dữ liệu người dùng nhập đều dùng tham số `?`. Riêng `getAllOrdersForAdmin()` tại [`DatabaseHelper.java:1039`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1039) nối chuỗi trạng thái, nhưng giá trị lấy từ các tab cố định; vẫn nên đổi sang tham số.

**17. Khi đổi giá sách, đơn cũ có đổi theo không?**
Không, vì `order_items` lưu giá tại lúc đặt. Giỏ hàng thì có, vì giá lấy trực tiếp từ `books`.

**18. Firestore khác cơ sở dữ liệu quan hệ thế nào?**
Firestore lưu document trong collection, không có JOIN. Vì vậy đơn hàng chứa luôn mảng `items` thay vì bảng riêng như SQLite.

### 7.3. Chức năng

**19. Trình bày luồng đặt hàng.**
Trả lời theo mục 4.9: kiểm tra ô nhập, mở transaction, tạo đơn, kiểm tra và trừ kho, thêm sách vào đơn, xóa giỏ, xác nhận transaction, đẩy lên Firestore.

**20. Hai người cùng mua cuốn cuối cùng thì sao?**
Trên cùng một máy, transaction bảo đảm đúng. Trên hai máy, hiện tại cả hai đều đặt được vì tồn kho được kiểm tra trong SQLite từng máy. Cần trừ kho bằng Firestore transaction.

**21. Hủy đơn thì tồn kho ra sao?**
`cancelOrder()` cộng lại số lượng từng sách rồi đổi trạng thái, trong một transaction. Giao diện chỉ cho khách hủy khi đơn đang chờ.

**22. Chat thời gian thực hoạt động thế nào?**
Firestore giữ kết nối và gọi `addSnapshotListener` mỗi khi collection thay đổi. Khi đóng màn hình phải gỡ listener.

**23. App phân quyền Admin thế nào?**
Dựa vào `role` khi đăng nhập và trong phiên. Đây là kiểm tra phía ứng dụng; muốn an toàn thật cần Security Rules phía Firestore.

**24. Mã QR thanh toán được tạo ra sao?**
App ghép URL của dịch vụ VietQR gồm ngân hàng, số tài khoản, số tiền, nội dung, rồi dùng Glide tải ảnh về. Tài khoản trong code là tài khoản mẫu.

**25. Chế độ tối hoạt động thế nào?**
Lưu lựa chọn vào SharedPreferences và gọi `AppCompatDelegate.setDefaultNightMode()`. Màu lấy từ `values` và `values-night`. Màn hình chờ áp dụng lại khi mở app.

**26. RecyclerView và Adapter làm gì?**
RecyclerView tái sử dụng view khi cuộn nên hiển thị danh sách dài mượt hơn. Adapter tạo ViewHolder và gắn dữ liệu vào từng dòng.

### 7.4. Hệ thống gợi ý

**27. Hệ thống gợi ý dùng thuật toán gì?**
Kết hợp lọc theo nội dung cho trang chủ và lọc cộng tác giữa sản phẩm cho mục mua kèm. Xem phần 5.

**28. Vì sao trọng số là 0.50, 0.35 và 0.15?**
Đây là lựa chọn theo kinh nghiệm: thể loại phản ánh sở thích rộng nhất, rồi tới tác giả, giá chỉ bổ trợ. Chưa được tối ưu bằng dữ liệu; có thể tinh chỉnh bằng A/B test hoặc đo Precision@K.

**29. Người dùng mới chưa có dữ liệu thì gợi ý gì?**
Trả về sách điểm cao và nhiều lượt đánh giá, gọi là xử lý cold start.

**30. Gợi ý có dùng AI hay học máy không?**
Đây là thuật toán gợi ý dựa trên luật và trọng số cố định, không có bước huấn luyện mô hình. Nên trả lời đúng như vậy dù README gọi là "AI Recommender".

**31. Đánh giá chất lượng gợi ý thế nào?**
Hiện chưa đo. Có thể chia dữ liệu theo thời gian rồi tính Precision@K, Recall@K, hoặc theo dõi tỷ lệ bấm vào sách gợi ý.

**32. Dữ liệu lớn lên thì có chậm không?**
Có, vì mỗi lần mở trang chủ đều tính lại trên toàn bộ sách. Khi dữ liệu lớn nên tính trước ở server rồi lưu kết quả.

### 7.5. Câu hỏi chốt

**33. Phần khó nhất là gì?**
Gợi ý: đồng bộ SQLite với Firestore và giữ tồn kho đúng khi đặt, hủy đơn. Hãy trả lời theo phần bạn thực sự đã làm.

**34. Nếu có thêm thời gian sẽ làm gì?**
Thống nhất trạng thái đơn, dùng ID toàn cục, thêm Security Rules, bỏ mật khẩu dạng văn bản thô, thông báo qua FCM và viết kiểm thử.

## 8. Kịch bản demo và bảng tra nhanh

### 8.1. Chuẩn bị

- Có mạng Internet.
- Android 13 trở lên: vào Cài đặt bật quyền thông báo cho app.
- Chạy thử toàn bộ kịch bản ít nhất một lần trước buổi vấn đáp.
- Mở sẵn trong Android Studio: `OrderRepository.java`, `DatabaseHelper.java`, `RecommenderEngine.java`.

### 8.2. Kịch bản khoảng 6 phút

| Thời gian | Thao tác | Nói gì |
|---|---|---|
| 0:00 | Bấm nút demo khách hàng ở màn hình đăng nhập | Đăng nhập thử Firebase trước, sau đó SQLite |
| 0:30 | Trang chủ, chỉ phần gợi ý | Gợi ý dựa trên đơn đã mua, yêu thích, đánh giá |
| 1:15 | Tìm kiếm và lọc theo giá | Truy vấn SQLite có tham số |
| 1:45 | Mở chi tiết sách, đọc thử, bấm yêu thích | Phần mua kèm tính từ các đơn |
| 2:30 | Thêm giỏ, thanh toán, áp mã `GIAM10`, chọn COD | Đặt hàng chạy trong transaction |
| 3:30 | Mở tab Đơn hàng | Tiến trình 4 bước |
| 4:00 | Đăng xuất, bấm nút demo Admin | Điều hướng theo vai trò |
| 4:20 | Xem thống kê | Số liệu lấy từ SQLite |
| 4:45 | Quản lý đơn, tab **Tất cả**, mở đơn vừa đặt và duyệt | Cập nhật SQLite và Firestore, hiện thông báo |
| 5:30 | Quay lại tài khoản khách, xem đơn | Trạng thái đã thay đổi |

**Tránh khi demo:** đừng tìm đơn mới ở tab chờ duyệt (mục 6.1), đừng quét mã ISBN thật (mục 4.6), và đừng dùng `BOOKLOVER` vì mức giảm khác nhãn hiển thị (mục 6.3).

### 8.3. Chức năng nằm ở file nào

| Chức năng | Màn hình | ViewModel | Repository |
|---|---|---|---|
| Đăng nhập, đăng ký | `LoginActivity`, `RegisterActivity` | `AuthViewModel` | `AuthRepository` |
| Trang chủ | `HomeFragment` | `HomeViewModel` | `BookRepository`, `CategoryRepository` |
| Tìm kiếm | `SearchActivity` | `BookViewModel` | `BookRepository` |
| Chi tiết sách | `BookDetailActivity` | `BookViewModel`, `ReviewViewModel` | `BookRepository`, `ReviewRepository` |
| Đánh giá | `WriteReviewActivity` | `ReviewViewModel` | `ReviewRepository` |
| Giỏ hàng | `CartFragment` | `CartViewModel` | `CartRepository` |
| Thanh toán | `CheckoutActivity` | `CheckoutViewModel` | `OrderRepository` |
| Đơn của khách | `OrdersFragment`, `OrderDetailActivity` | `OrderViewModel` | `OrderRepository` |
| Địa chỉ | `AddressListActivity`, `AddEditAddressActivity` | `AddressViewModel` | `AddressRepository` |
| Chat | `ChatActivity`, `AdminChatListActivity` | `ChatViewModel` | `ChatRepository` |
| Thống kê | `AdminDashboardActivity` | `AdminDashboardViewModel` | `AdminRepository` |
| Quản lý sách | `AdminBooksActivity`, `AdminAddEditBookActivity` | `AdminBookViewModel` | `BookRepository` |
| Quản lý danh mục | `AdminCategoriesActivity` | `AdminCategoryViewModel` | `CategoryRepository` |
| Quản lý đơn | `AdminOrdersActivity`, `AdminOrderDetailActivity` | `AdminOrderViewModel` | `OrderRepository` |
| Quản lý người dùng | `AdminUsersActivity` | `AdminUserViewModel` | `AdminRepository` |
