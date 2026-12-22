# Vấn đáp code dự án BookStore

Tài liệu này dành cho phần giảng viên chỉ vào code và hỏi. Mọi đoạn code trong phần 2 được trích nguyên từ repo. Phần tổng quan dự án, dữ liệu và kịch bản demo nằm ở `TAI_LIEU_VAN_DAP_BOOKSTORE.md`.

**Cách học:** mở file thật trong Android Studio, đọc từng đoạn ở phần 2 rồi tự giải thích thành tiếng. Sau đó làm phần 3 và tự kiểm tra bằng phần 4.

## 1. Cách trả lời khi bị chỉ vào một đoạn code

### 1.1. Bốn câu cần nói

1. Hàm này nhận vào gì?
2. Nó đọc hoặc ghi bảng, collection nào?
3. Nó trả về gì?
4. Màn hình nào gọi nó?

Ví dụ với `addToCart()`:

> "Hàm nhận mã người dùng, mã sách và số lượng. Nó tìm trong bảng `cart` xem sách đã có chưa; có thì cộng số lượng, chưa có thì thêm dòng mới. Kết quả là LiveData báo thành công hay lỗi. Trang chi tiết sách gọi hàm này qua BookViewModel."

### 1.2. Cú pháp hay bị hỏi

| Cú pháp | Ý nghĩa | Gặp ở đâu |
|---|---|---|
| `() -> { ... }` | Lambda: truyền một đoạn code để chạy sau | `execute()`, `setOnClickListener()`, `observe()` |
| `Resource<T>` | Generic: `T` là kiểu dữ liệu bất kỳ, xác định khi dùng | Kết quả của Repository |
| `final` trước biến dùng trong lambda | Java yêu cầu biến cục bộ dùng trong lambda không bị gán lại | `finalFullName` trong `AuthRepository` |
| `Cursor` | Con trỏ duyệt từng dòng kết quả SQL, dùng xong phải `close()` | `DatabaseHelper` |
| `ContentValues` | Cặp tên cột và giá trị để thêm hoặc sửa dữ liệu | `insert()`, `update()` |
| `try / catch / finally` | `finally` luôn chạy, dù có lỗi hay không | `createOrder()` |
| `synchronized` | Mỗi lúc chỉ một luồng được vào khối lệnh | `AppExecutors` |
| `a ? b : c` | Nếu `a` đúng thì lấy `b`, sai thì lấy `c` | Khắp dự án |
| `implements Serializable` | Cho phép gửi đối tượng qua Intent | `Book`, `Order` |

## 2. Giải thích từng đoạn code

### 2.1. View gọi ViewModel

Trích [`HomeFragment.java:139`](../app/src/main/java/com/example/book_selling_app/HomeFragment.java#L139) đến dòng 147:

```java
private void loadBooks(int categoryId, String categoryName) {
    if (categoryId == -1) {
        binding.tvSectionTitle.setText("Sách nổi bật");
        homeViewModel.getFeaturedBooks().observe(getViewLifecycleOwner(), this::handleBooksResult);
    } else {
        binding.tvSectionTitle.setText("Sách: " + categoryName);
        homeViewModel.getBooksByCategory(categoryId).observe(getViewLifecycleOwner(), this::handleBooksResult);
    }
}
```

- `categoryId == -1` nghĩa là chọn "Tất cả", nên tải sách nổi bật; ngược lại tải theo thể loại.
- `observe()` đăng ký nhận kết quả. Mỗi khi LiveData có giá trị mới, `handleBooksResult` được gọi.
- `getViewLifecycleOwner()` gắn việc quan sát với vòng đời của giao diện Fragment, nên giao diện bị hủy thì tự ngừng nhận.

**Hỏi:** `this::handleBooksResult` là gì?

**Đáp:** Là tham chiếu hàm, viết gọn của `resource -> handleBooksResult(resource)`.

### 2.2. ViewModel gọi Repository

Trích [`HomeViewModel.java:17`](../app/src/main/java/com/example/book_selling_app/viewmodels/HomeViewModel.java#L17) đến dòng 30:

```java
public class HomeViewModel extends AndroidViewModel {

    private final BookRepository bookRepository;
    private final CategoryRepository categoryRepository;

    public HomeViewModel(@NonNull Application application) {
        super(application);
        this.bookRepository = new BookRepository(application);
        this.categoryRepository = new CategoryRepository(application);
    }

    public LiveData<Resource<List<Book>>> getFeaturedBooks() {
        return bookRepository.getFeaturedBooks();
    }
```

- Kế thừa `AndroidViewModel` để có `Application`, dùng làm `Context` cho Repository.
- ViewModel không biết dữ liệu đến từ đâu và không giữ tham chiếu tới Fragment.

**Hỏi:** ViewModel chỉ gọi lại Repository thì có thừa không?

**Đáp:** Hiện nó mỏng, nhưng giữ cho View không phụ thuộc trực tiếp vào Repository. Đây cũng là nơi đặt xử lý riêng của màn hình khi cần.

### 2.3. Repository: đọc máy trước, mạng sau

Trích [`BookRepository.java:57`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L57) đến dòng 76:

```java
public LiveData<Resource<List<Book>>> getFeaturedBooks() {
    MutableLiveData<Resource<List<Book>>> result = new MutableLiveData<>();
    result.setValue(Resource.loading());

    appExecutors.diskIO().execute(() -> {
        try {
            List<Book> localBooks = dbHelper.getAllBooks(true);
            result.postValue(Resource.success(localBooks));

            fetchBooksFromFirestore(() -> {
                List<Book> updated = dbHelper.getAllBooks(true);
                result.postValue(Resource.success(updated));
            });
        } catch (Exception e) {
            result.postValue(Resource.error("Lỗi tải sách nổi bật: " + e.getMessage(), null));
        }
    });

    return result;
}
```

Thứ tự thực tế:

1. Tạo `result`, phát `LOADING`.
2. Đưa đoạn lambda vào luồng nền rồi **trả `result` về ngay**, chưa có dữ liệu.
3. Luồng nền đọc SQLite và phát `SUCCESS` lần 1.
4. Tải Firestore, lưu vào SQLite, đọc lại và phát `SUCCESS` lần 2.

**Hỏi:** Vì sao `return result` chạy trước khi có dữ liệu?

**Đáp:** Vì truy vấn chạy ở luồng khác. Hàm trả về một "hộp" LiveData rỗng, dữ liệu được bỏ vào sau và View được báo.

**Hỏi:** Vì sao truyền `() -> { ... }` vào `fetchBooksFromFirestore`?

**Đáp:** Đó là callback. Việc tải mạng mất thời gian nên phải chờ đồng bộ xong mới đọc lại SQLite.

### 2.4. Luồng nền

Trích [`AppExecutors.java:23`](../app/src/main/java/com/example/book_selling_app/data/utils/AppExecutors.java#L23) đến dòng 35:

```java
public static AppExecutors getInstance() {
    if (sInstance == null) {
        synchronized (LOCK) {
            if (sInstance == null) {
                sInstance = new AppExecutors(
                        Executors.newFixedThreadPool(3),
                        new MainThreadExecutor()
                );
            }
        }
    }
    return sInstance;
}
```

- Đây là mẫu Singleton: cả ứng dụng dùng chung một đối tượng.
- Kiểm tra `null` hai lần: lần ngoài để tránh khóa không cần thiết, lần trong để hai luồng không cùng tạo đối tượng.
- `newFixedThreadPool(3)` tạo nhóm 3 luồng dùng lại nhiều lần.

**Hỏi:** Có gì cần cải thiện?

**Đáp:** Biến `sInstance` nên khai báo `volatile` để mẫu kiểm tra hai lần an toàn hoàn toàn giữa các luồng.

### 2.5. Đăng nhập

Khi Firebase xác nhận đúng mật khẩu và đã đọc được hồ sơ:

Trích [`AuthRepository.java:92`](../app/src/main/java/com/example/book_selling_app/repositories/AuthRepository.java#L92) đến dòng 103:

```java
appExecutors.diskIO().execute(() -> {
    long localId = dbHelper.insertOrUpdateUserFromFirebase(finalFullName, email, finalPhone, finalAddress, finalRole, finalActive);
    User localUser = dbHelper.getUserByEmail(email);
    if (localUser != null) {
        sessionManager.createLoginSession((int) localId, finalFullName, email, finalRole);
        result.postValue(Resource.success(localUser));
    } else {
        User u = new User((int) localId, finalFullName, email, finalPhone, finalAddress, finalRole, finalActive);
        sessionManager.createLoginSession((int) localId, finalFullName, email, finalRole);
        result.postValue(Resource.success(u));
    }
});
```

Khi Firebase thất bại, chuyển sang SQLite:

Trích [`AuthRepository.java:116`](../app/src/main/java/com/example/book_selling_app/repositories/AuthRepository.java#L116) đến dòng 124:

```java
} else {
    // Fallback: Check local SQLite for initial accounts or offline login
    appExecutors.diskIO().execute(() -> {
        User localUser = dbHelper.loginUser(email, password);
        if (localUser != null) {
            if (!localUser.isActive()) {
                result.postValue(Resource.error("Tài khoản của bạn đã bị khóa bởi Quản trị viên.", null));
                return;
            }
```

- Hai trường hợp đều kết thúc bằng `createLoginSession()` để lưu phiên.
- Ở nhánh SQLite, đăng nhập xong app còn thử đăng ký tài khoản đó lên Firebase ở chế độ nền.

**Hỏi:** Vì sao có biến `finalFullName`, `finalRole`?

**Đáp:** `fullName` và `role` bị gán lại ở trên khi thiếu dữ liệu, nên không dùng trực tiếp trong lambda được. Phải chép sang biến `final`.

**Hỏi:** Vì sao lưu ID của SQLite chứ không lưu UID của Firebase?

**Đáp:** Các bảng `cart`, `orders`, `favorites` đều dùng `user_id` kiểu số. Nhược điểm là ID này chỉ đúng trong một máy.

### 2.6. Thêm vào giỏ hàng

Trích [`CartRepository.java:77`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L77) đến dòng 99:

```java
SQLiteDatabase db = dbHelper.getWritableDatabase();
Cursor cursor = db.rawQuery("SELECT id, quantity FROM " + DatabaseHelper.TABLE_CART
                + " WHERE user_id = ? AND book_id = ?",
        new String[]{String.valueOf(userId), String.valueOf(bookId)});

if (cursor != null && cursor.moveToFirst()) {
    int cartId = cursor.getInt(0);
    int currentQty = cursor.getInt(1);
    cursor.close();

    ContentValues cv = new ContentValues();
    cv.put(DatabaseHelper.COLUMN_CART_QUANTITY, currentQty + quantity);
    db.update(DatabaseHelper.TABLE_CART, cv, "id = ?", new String[]{String.valueOf(cartId)});
} else {
    if (cursor != null) cursor.close();
    ContentValues cv = new ContentValues();
    cv.put(DatabaseHelper.COLUMN_CART_USER_ID, userId);
    cv.put(DatabaseHelper.COLUMN_CART_BOOK_ID, bookId);
    cv.put(DatabaseHelper.COLUMN_CART_QUANTITY, quantity);
    db.insert(DatabaseHelper.TABLE_CART, null, cv);
}

result.postValue(Resource.success(true));
```

- `moveToFirst()` trả `true` khi có ít nhất một dòng, tức sách đã có trong giỏ.
- `"id = ?"` cùng mảng giá trị là điều kiện `WHERE`.

**Hỏi:** Nếu bỏ phần kiểm tra và luôn `insert` thì sao?

**Đáp:** Cùng một sách sẽ nằm thành nhiều dòng trong giỏ, vì bảng `cart` không có ràng buộc duy nhất theo người dùng và sách.

**Hỏi:** Quên `cursor.close()` thì sao?

**Đáp:** Rò rỉ bộ nhớ và tài nguyên cơ sở dữ liệu.

### 2.7. Tạo đơn hàng

Đây là hàm quan trọng nhất. Kiểm tra và trừ kho cho từng sách:

Trích [`OrderRepository.java:80`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L80) đến dòng 93:

```java
if (bStock < qty) {
    c.close();
    throw new Exception("Sách \"" + bTitle + "\" chỉ còn " + bStock + " cuốn trong kho, không đủ số lượng đặt.");
}

// Deduct stock in database
db.execSQL("UPDATE " + DatabaseHelper.TABLE_BOOKS + " SET " + DatabaseHelper.COLUMN_BOOK_STOCK + " = " + DatabaseHelper.COLUMN_BOOK_STOCK + " - ? WHERE " + DatabaseHelper.COLUMN_BOOK_ID + " = ?", new Object[]{qty, bookId});

ContentValues itemValues = new ContentValues();
itemValues.put(DatabaseHelper.COLUMN_ITEM_ORDER_ID, orderId);
itemValues.put(DatabaseHelper.COLUMN_ITEM_BOOK_ID, bookId);
itemValues.put(DatabaseHelper.COLUMN_ITEM_QUANTITY, qty);
itemValues.put(DatabaseHelper.COLUMN_ITEM_PRICE, bPrice);
db.insert(DatabaseHelper.TABLE_ORDER_ITEMS, null, itemValues);
```

Kết thúc transaction:

Trích [`OrderRepository.java:107`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L107) đến dòng 109:

```java
// Clear cart
db.delete(DatabaseHelper.TABLE_CART, "user_id = ?", new String[]{String.valueOf(userId)});
db.setTransactionSuccessful();
```

Trích [`OrderRepository.java:125`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L125) đến dòng 133:

```java
        } else {
            result.postValue(Resource.error("Không thể tạo đơn hàng", null));
        }
    } catch (Exception e) {
        result.postValue(Resource.error("Lỗi khi tạo đơn hàng: " + e.getMessage(), null));
    } finally {
        db.endTransaction();
    }
});
```

| Lệnh | Tác dụng |
|---|---|
| `beginTransaction()` | Bắt đầu nhóm thay đổi |
| `setTransactionSuccessful()` | Đánh dấu mọi việc đã ổn |
| `endTransaction()` | Đã đánh dấu thì lưu, chưa đánh dấu thì hoàn tác |

**Hỏi:** Sách thứ ba hết hàng, hai sách đầu đã trừ kho thì sao?

**Đáp:** `throw` nhảy sang `catch`, bỏ qua `setTransactionSuccessful()`. Khi `finally` gọi `endTransaction()`, toàn bộ được hoàn tác, kể cả hai lần trừ kho và dòng trong `orders`.

**Hỏi:** Vì sao đặt `endTransaction()` trong `finally`?

**Đáp:** Để chắc chắn luôn được gọi. Nếu quên, cơ sở dữ liệu có thể bị giữ khóa.

**Hỏi:** Vì sao lưu giá vào `order_items`?

**Đáp:** Để đơn cũ không đổi khi Admin sửa giá sách.

**Hỏi:** Ghi Firestore có nằm trong transaction không?

**Đáp:** Không. Transaction chỉ áp dụng cho SQLite. Nếu ghi Firestore thất bại, đơn vẫn có trên máy.

### 2.8. Hủy đơn và hoàn kho

Trích [`DatabaseHelper.java:1079`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1079) đến dòng 1113:

```java
public int cancelOrder(int orderId) {
    SQLiteDatabase db = this.getWritableDatabase();
    db.beginTransaction();
    try {
        // Check current status
        Cursor checkCursor = db.rawQuery("SELECT status FROM " + TABLE_ORDERS + " WHERE id = ?", new String[]{String.valueOf(orderId)});
        String currentStatus = "";
        if (checkCursor != null && checkCursor.moveToFirst()) {
            currentStatus = checkCursor.getString(0);
            checkCursor.close();
        }
        if ("CANCELLED".equalsIgnoreCase(currentStatus) || "ĐÃ HỦY".equalsIgnoreCase(currentStatus)) {
            db.setTransactionSuccessful();
            return 1; // already cancelled
        }

        // Restore book stock from order_items
        Cursor itemsCursor = db.rawQuery("SELECT book_id, quantity FROM " + TABLE_ORDER_ITEMS + " WHERE order_id = ?", new String[]{String.valueOf(orderId)});
        if (itemsCursor != null && itemsCursor.moveToFirst()) {
            do {
                int bookId = itemsCursor.getInt(0);
                int qty = itemsCursor.getInt(1);
                db.execSQL("UPDATE " + TABLE_BOOKS + " SET " + COLUMN_BOOK_STOCK + " = " + COLUMN_BOOK_STOCK + " + ? WHERE " + COLUMN_BOOK_ID + " = ?", new Object[]{qty, bookId});
            } while (itemsCursor.moveToNext());
            itemsCursor.close();
        }

        ContentValues cv = new ContentValues();
        cv.put(COLUMN_ORDER_STATUS, "CANCELLED");
        int rows = db.update(TABLE_ORDERS, cv, COLUMN_ORDER_ID + " = ?", new String[]{String.valueOf(orderId)});
        db.setTransactionSuccessful();
        return rows;
    } finally {
        db.endTransaction();
    }
```

- Đơn đã hủy thì trả về ngay, tránh cộng kho hai lần.
- Hoàn kho và đổi trạng thái nằm chung một transaction.

**Hỏi:** Hàm này có chặn hủy đơn đang giao không?

**Đáp:** Không. Giao diện chỉ hiện nút hủy ở trạng thái phù hợp, còn tầng dữ liệu chưa kiểm tra. Nên bổ sung điều kiện tại đây.

### 2.9. Tìm kiếm có điều kiện

Trích [`DatabaseHelper.java:882`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L882) đến dòng 905:

```java
StringBuilder query = new StringBuilder("SELECT b.id, b.title, b.author, b.price, b.original_price, b.discount, b.rating, b.review_count, b.image_url, b.description, b.stock, c.name, b.category_id FROM "
        + TABLE_BOOKS + " b LEFT JOIN " + TABLE_CATEGORIES + " c ON b.category_id = c.id WHERE b.is_active = 1");
List<String> args = new ArrayList<>();

if (keyword != null && !keyword.trim().isEmpty()) {
    query.append(" AND (b.title LIKE ? OR b.author LIKE ?)");
    args.add("%" + keyword.trim() + "%");
    args.add("%" + keyword.trim() + "%");
}

if (categoryId != null && categoryId > 0) {
    query.append(" AND b.category_id = ?");
    args.add(String.valueOf(categoryId));
}

if (minPrice != null && minPrice > 0) {
    query.append(" AND b.price >= ?");
    args.add(String.valueOf(minPrice));
}

if (maxPrice != null && maxPrice > 0) {
    query.append(" AND b.price <= ?");
    args.add(String.valueOf(maxPrice));
}
```

- Câu SQL luôn có `WHERE b.is_active = 1`, nên các điều kiện sau chỉ cần nối `AND`.
- `LIKE '%từ khóa%'` tìm chuỗi nằm ở bất kỳ vị trí nào.
- `LEFT JOIN` giữ lại sách kể cả khi không có danh mục tương ứng; `INNER JOIN` sẽ bỏ các sách đó.

**Hỏi:** Vì sao `args` là danh sách `String` dù giá là số?

**Đáp:** `rawQuery()` của Android chỉ nhận tham số kiểu `String[]`.

**Hỏi:** Giá được truyền dạng chuỗi có so sánh đúng không?

**Đáp:** Có. Cột `price` kiểu `REAL` nên SQLite đổi tham số về số trước khi so sánh.

### 2.10. Đồng bộ từ Firestore về SQLite

Trích [`DatabaseHelper.java:1427`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1427) đến dòng 1444:

```java
public void upsertBookFromFirebase(int id, int catId, String title, String author, double price, double origPrice, int discount, double rating, int reviews, String image, String desc, int stock, boolean isActive) {
    SQLiteDatabase db = this.getWritableDatabase();
    ContentValues cv = new ContentValues();
    cv.put(COLUMN_BOOK_ID, id);
    cv.put(COLUMN_BOOK_CAT_ID, catId);
    cv.put(COLUMN_BOOK_TITLE, title);
    cv.put(COLUMN_BOOK_AUTHOR, author);
    cv.put(COLUMN_BOOK_PRICE, price);
    cv.put(COLUMN_BOOK_ORIGINAL_PRICE, origPrice);
    cv.put(COLUMN_BOOK_DISCOUNT, discount);
    cv.put(COLUMN_BOOK_RATING, rating);
    cv.put(COLUMN_BOOK_REVIEWS, reviews);
    cv.put(COLUMN_BOOK_IMAGE, image);
    cv.put(COLUMN_BOOK_DESC, desc);
    cv.put(COLUMN_BOOK_STOCK, stock);
    cv.put(COLUMN_BOOK_ACTIVE, isActive ? 1 : 0);
    db.insertWithOnConflict(TABLE_BOOKS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
}
```

- "Upsert" là thêm nếu chưa có, thay nếu đã có. `CONFLICT_REPLACE` xóa dòng trùng khóa rồi chèn dòng mới.

**Hỏi:** Nếu máy và Firestore khác nhau thì bên nào thắng?

**Đáp:** Firestore ghi đè. Code chưa so thời gian cập nhật.

### 2.11. Tính lại điểm đánh giá

Trích [`DatabaseHelper.java:1284`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1284) đến dòng 1300:

```java
private void updateBookRatingAndCount(SQLiteDatabase db, int bookId) {
    try {
        Cursor cursor = db.rawQuery("SELECT AVG(" + COLUMN_REV_RATING + "), COUNT(*) FROM " + TABLE_REVIEWS + " WHERE " + COLUMN_REV_BOOK_ID + " = ?",
                new String[]{String.valueOf(bookId)});
        if (cursor != null && cursor.moveToFirst()) {
            double avg = cursor.getDouble(0);
            int count = cursor.getInt(1);
            cursor.close();
            avg = Math.round(avg * 10.0) / 10.0;
            ContentValues bCv = new ContentValues();
            bCv.put(COLUMN_BOOK_RATING, avg);
            bCv.put(COLUMN_BOOK_REVIEWS, count);
            db.update(TABLE_BOOKS, bCv, COLUMN_BOOK_ID + " = ?", new String[]{String.valueOf(bookId)});
        }
    } catch (Exception ignored) {
    }
}
```

- `AVG` và `COUNT` do SQLite tính.
- `Math.round(avg * 10.0) / 10.0` làm tròn một chữ số thập phân, ví dụ 4.666 thành 4.7.

**Hỏi:** Vì sao lưu sẵn điểm trong `books` thay vì tính mỗi lần?

**Đáp:** Danh sách sách hiển thị điểm liên tục; lưu sẵn thì không phải tính lại cho từng cuốn.

### 2.12. Áp dụng voucher

Trích [`CheckoutActivity.java:129`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L129) đến dòng 157:

```java
double discount = 0;
switch (code) {
    case "GIAM10":
        discount = subtotalAmount * 0.10;
        break;
    case "GIAM30K":
        if (subtotalAmount < 100000) {
            binding.tilVoucherCode.setError("Đơn hàng tối thiểu 100.000 đ để áp dụng mã này");
            return;
        }
        discount = 30000;
        break;
    case "BOOKLOVER":
        discount = 20000;
        break;
    case "WELCOME50":
        if (subtotalAmount < 200000) {
            binding.tilVoucherCode.setError("Đơn hàng tối thiểu 200.000 đ để áp dụng mã này");
            return;
        }
        discount = 50000;
        break;
    default:
        binding.tilVoucherCode.setError("Mã giảm giá không tồn tại hoặc đã hết hạn");
        return;
}

appliedVoucherCode = code;
discountAmount = Math.min(discount, subtotalAmount);
```

- `return` trong `case` dừng cả hàm nên mã không được áp dụng.
- `Math.min(discount, subtotalAmount)` chặn trường hợp giảm nhiều hơn tiền hàng.

**Hỏi:** Quên `break` thì sao?

**Đáp:** Chương trình chạy tiếp xuống `case` sau, làm sai mức giảm.

### 2.13. Gợi ý sách

Cộng điểm từ sách đã mua:

Trích [`RecommenderEngine.java:69`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L69) đến dòng 75:

```java
purchasedBookIds.add(bId);
categoryWeights.put(catId, categoryWeights.getOrDefault(catId, 0.0) + 3.0);
if (author != null && !author.isEmpty()) {
    authorWeights.put(author, authorWeights.getOrDefault(author, 0.0) + 3.0);
}
totalPricePurchased += price;
totalInteractions++;
```

Chấm điểm từng sách:

Trích [`RecommenderEngine.java:146`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L146) đến dòng 161:

```java
double catScore = categoryWeights.getOrDefault(book.getCategoryId(), 0.0) / maxCatW;
double authScore = (book.getAuthor() != null)
        ? authorWeights.getOrDefault(book.getAuthor(), 0.0) / maxAuthW
        : 0.0;

double priceDiff = Math.abs(book.getPrice() - avgPreferredPrice);
double priceScore = Math.max(0.0, 1.0 - (priceDiff / Math.max(avgPreferredPrice, 150000.0)));

double contentSimilarity = (catScore * 0.50) + (authScore * 0.35) + (priceScore * 0.15);

double bookBias = book.getRating() - globalMeanRating;
double predictedRating = globalMeanRating + bookBias + (contentSimilarity * 2.0);

if (alreadyBought) {
    predictedRating -= 2.0;
}
```

- `getOrDefault(catId, 0.0)` trả 0 khi thể loại chưa có điểm.
- Chia cho `maxCatW` và `maxAuthW` để đưa điểm về khoảng 0 đến 1.
- `Math.max(0.0, ...)` không cho điểm giá bị âm.

**Hỏi:** Vì sao `maxCatW` bắt đầu bằng 0.01 thay vì 0?

**Đáp:** Để tránh chia cho 0 khi chưa có điểm nào.

**Hỏi:** `compareTo()` trong `ScoredBook` so `other` với `this` để làm gì?

**Đáp:** Để sắp xếp giảm dần, sách điểm cao đứng trước.

### 2.14. Danh sách "cũng mua"

Trích [`RecommenderEngine.java:216`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L216) đến dòng 229:

```java
    String coQuery = "SELECT book_id, COUNT(*) as cnt FROM " + DatabaseHelper.TABLE_ORDER_ITEMS
            + " WHERE order_id IN (" + inClause + ") AND book_id != ? "
            + " GROUP BY book_id ORDER BY cnt DESC";

    Cursor cCo = db.rawQuery(coQuery, new String[]{String.valueOf(targetBookId)});
    if (cCo != null && cCo.moveToFirst()) {
        do {
            int bId = cCo.getInt(0);
            int cnt = cCo.getInt(1);
            coOccurrenceCounts.put(bId, cnt);
        } while (cCo.moveToNext());
        cCo.close();
    }
}
```

- `GROUP BY book_id` gom theo sách, `COUNT(*)` đếm số lần mua chung.
- `book_id != ?` loại chính cuốn đang xem.

**Hỏi:** Đoạn này có điểm nào chưa tốt?

**Đáp:** SQL đã sắp xếp giảm dần nhưng kết quả được cho vào `HashMap`, vốn không giữ thứ tự. Đổi thành `LinkedHashMap` là giữ được.

### 2.15. Chat thời gian thực

Trích [`ChatRepository.java:102`](../app/src/main/java/com/example/book_selling_app/repositories/ChatRepository.java#L102) đến dòng 111:

```java
public ListenerRegistration listenMessages(String channelId, OnMessagesListener listener) {
    return mFirestore.collection("chats")
            .document(channelId)
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener((value, error) -> {
                if (error != null) {
                    if (listener != null) listener.onError(error.getMessage());
                    return;
                }
```

Trích [`ChatActivity.java:188`](../app/src/main/java/com/example/book_selling_app/ChatActivity.java#L188) đến dòng 194:

```java
@Override
protected void onDestroy() {
    super.onDestroy();
    if (messageListenerRegistration != null) {
        messageListenerRegistration.remove();
    }
}
```

- `addSnapshotListener` chạy lại mỗi khi có tin mới, khác với `get()` chỉ lấy một lần.
- Hàm trả về `ListenerRegistration` để màn hình gỡ khi đóng.

**Hỏi:** Không gỡ listener thì sao?

**Đáp:** Listener vẫn chạy ngầm, tốn mạng và giữ tham chiếu tới Activity đã đóng, gây rò rỉ bộ nhớ.

### 2.16. Adapter của RecyclerView

Trích [`BookAdapter.java:44`](../app/src/main/java/com/example/book_selling_app/adapters/BookAdapter.java#L44) đến dòng 59:

```java
@NonNull
@Override
public BookViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
    ItemBookCardBinding binding = ItemBookCardBinding.inflate(
            LayoutInflater.from(context), parent, false);
    return new BookViewHolder(binding);
}

@Override
public void onBindViewHolder(@NonNull BookViewHolder holder, int position) {
    Book book = bookList.get(position);

    holder.binding.tvBookTitle.setText(book.getTitle());
    holder.binding.tvBookAuthor.setText(book.getAuthor());
    holder.binding.tvRatingScore.setText(String.valueOf(book.getRating()));
    holder.binding.tvReviewCount.setText("(" + book.getReviewCount() + ")");
```

| Hàm | Khi nào chạy |
|---|---|
| `onCreateViewHolder()` | Khi cần tạo khung giao diện mới cho một dòng |
| `onBindViewHolder()` | Khi gắn dữ liệu của một vị trí vào khung có sẵn |
| `getItemCount()` | Cho biết có bao nhiêu dòng |

**Hỏi:** Vì sao phần giảm giá trong Adapter phải có cả `VISIBLE` lẫn `GONE`?

**Đáp:** Vì khung được tái sử dụng. Nếu chỉ bật mà không tắt, sách không giảm giá có thể hiện nhãn của sách trước đó.

**Hỏi:** Vì sao dùng interface `OnBookClickListener`?

**Đáp:** Để Adapter không quyết định mở màn hình nào. Màn hình dùng Adapter tự xử lý, nên Adapter dùng lại được ở nhiều nơi.

## 3. Bài tập sửa code tại chỗ

Các lời giải dưới đây chưa được biên dịch, vì máy soạn tài liệu chưa build được dự án. Hãy tự làm thử trong Android Studio trước buổi vấn đáp, trên một nhánh riêng.

### 3.1. Dễ: thêm mã giảm giá

**Yêu cầu:** mã `SINHVIEN20` giảm 20%, tối đa 40.000 đ, đơn từ 150.000 đ.

Thêm vào `switch` tại [`CheckoutActivity.java:130`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L130), trước `default`:

```java
case "SINHVIEN20":
    if (subtotalAmount < 150000) {
        binding.tilVoucherCode.setError("Đơn hàng tối thiểu 150.000 đ để áp dụng mã này");
        return;
    }
    discount = Math.min(subtotalAmount * 0.20, 40000);
    break;
```

Kiểm tra: đơn 100.000 đ báo lỗi, đơn 160.000 đ giảm 32.000 đ, đơn 300.000 đ giảm 40.000 đ.

### 3.2. Dễ: chỉ tìm sách từ 4 sao

Tầng dữ liệu đã hỗ trợ `minRating`, nhưng màn hình đang truyền `null`. Sửa lời gọi tại [`SearchActivity.java:190`](../app/src/main/java/com/example/book_selling_app/SearchActivity.java#L190):

```java
bookViewModel.searchBooks(currentKeyword, selectedCategoryId,
        selectedMinPrice, selectedMaxPrice, 4.0f, selectedSortBy)
```

### 3.3. Dễ: giữ đúng thứ tự sách mua kèm

Sửa [`RecommenderEngine.java:207`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L207) và thêm `import java.util.LinkedHashMap;`:

```java
Map<Integer, Integer> coOccurrenceCounts = new LinkedHashMap<>();
```

### 3.4. Vừa: sắp xếp theo tên sách

**Bước 1.** Thêm nút vào nhóm `rgSort` trong `bottom_sheet_filter_search.xml`:

```xml
<RadioButton
    android:id="@+id/rbSortTitle"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:text="Tên sách: A đến Z"
    android:textColor="@color/text_primary" />
```

**Bước 2.** Thêm nhánh sau `RATING` khi bấm áp dụng ([`SearchActivity.java:152`](../app/src/main/java/com/example/book_selling_app/SearchActivity.java#L152)):

```java
} else if (sortId == R.id.rbSortTitle) {
    selectedSortBy = "TITLE";
```

**Bước 3.** Để mở lại bộ lọc vẫn thấy lựa chọn cũ, thêm nhánh sau `RATING` ([`SearchActivity.java:118`](../app/src/main/java/com/example/book_selling_app/SearchActivity.java#L118)):

```java
} else if ("TITLE".equals(selectedSortBy)) {
    filterBinding.rbSortTitle.setChecked(true);
```

**Bước 4.** Thêm nhánh vào câu SQL ([`DatabaseHelper.java:916`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L916)):

```java
} else if ("TITLE".equalsIgnoreCase(sortBy)) {
    query.append(" ORDER BY b.title COLLATE LOCALIZED ASC");
```

`COLLATE LOCALIZED` là cách Android sắp xếp theo ngôn ngữ của máy.

### 3.5. Vừa: chặn số lượng trong giỏ theo tồn kho

**Bước 1.** Trong `getCartItems()` tại [`CartRepository.java:30`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L30), thêm `b.stock` vào cuối danh sách cột của `SELECT`, rồi đọc cột thứ 9 (chỉ số 8):

```java
book.setStock(cursor.getInt(8));
```

**Bước 2.** Thêm vào đầu xử lý nút cộng tại [`CartAdapter.java:64`](../app/src/main/java/com/example/book_selling_app/adapters/CartAdapter.java#L64) và `import android.widget.Toast;`:

```java
if (item.getBook() != null && item.getQuantity() >= item.getBook().getStock()) {
    Toast.makeText(context, "Kho chỉ còn " + item.getBook().getStock() + " cuốn!", Toast.LENGTH_SHORT).show();
    return;
}
```

Lỗi hay gặp: chỉ làm bước 2. Khi đó `getStock()` luôn bằng 0 vì chưa đọc từ cơ sở dữ liệu, nên không tăng được số lượng.

### 3.6. Vừa: sửa trạng thái đơn mới

**Vấn đề:** đơn mới lưu `"CHỜ XỬ LÝ"`, trong khi tab Admin lọc `'PENDING'`.

**Bước 1.** Đổi `"CHỜ XỬ LÝ"` thành `"PENDING"` ở cả [`OrderRepository.java:54`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L54) và [`OrderRepository.java:116`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L116).

**Bước 2.** Danh sách đơn của khách đang in thẳng trạng thái ([`OrdersFragment.java:71`](../app/src/main/java/com/example/book_selling_app/OrdersFragment.java#L71)), nên cần đổi sang tiếng Việt khi hiển thị:

```java
private String statusLabel(String status) {
    if (status == null) return "";
    switch (status) {
        case "PENDING":   return "CHỜ XỬ LÝ";
        case "CONFIRMED": return "ĐÃ DUYỆT";
        case "SHIPPING":  return "ĐANG GIAO";
        case "DELIVERED": return "ĐÃ GIAO HÀNG";
        case "CANCELLED": return "ĐÃ HỦY ĐƠN";
        default:          return status;
    }
}
```

Hóa đơn chia sẻ ([`OrderDetailActivity.java:227`](../app/src/main/java/com/example/book_selling_app/OrderDetailActivity.java#L227)) cũng in thẳng trạng thái nên cần đổi tương tự. Đơn đã lưu từ trước vẫn mang giá trị cũ ở cả SQLite và Firestore.

### 3.7. Khó: chỉ cho người đã nhận hàng đánh giá

**Bước 1.** Thêm hàm vào `DatabaseHelper`:

```java
public boolean hasReceivedBook(int userId, int bookId) {
    SQLiteDatabase db = this.getReadableDatabase();
    Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_ORDER_ITEMS + " oi "
            + "JOIN " + TABLE_ORDERS + " o ON oi.order_id = o.id "
            + "WHERE o.user_id = ? AND oi.book_id = ? AND o.status = 'DELIVERED'",
            new String[]{String.valueOf(userId), String.valueOf(bookId)});
    boolean received = c.moveToFirst() && c.getInt(0) > 0;
    c.close();
    return received;
}
```

**Bước 2.** Trong `insertReview()` tại [`ReviewRepository.java:41`](../app/src/main/java/com/example/book_selling_app/repositories/ReviewRepository.java#L41), kiểm tra ở đầu khối `try`:

```java
if (!dbHelper.hasReceivedBook(userId, bookId)) {
    result.postValue(Resource.error("Bạn cần mua và nhận sách trước khi đánh giá", null));
    return;
}
```

Đặt kiểm tra ở Repository thay vì chỉ ẩn nút, vì có nhiều màn hình cùng mở được trang viết đánh giá.

## 4. Luyện tập: đọc code và đoán kết quả

### 4.1. Câu hỏi

Che phần đáp án và tự trả lời.

1. Giỏ đã có 2 cuốn A. Bấm thêm 3 cuốn A nữa. Bảng `cart` có mấy dòng cho A, số lượng bao nhiêu?
2. Kho còn 1 cuốn B, giỏ có 2 cuốn B. Bấm đặt hàng thì bảng `orders` có thêm dòng không? Giỏ có bị xóa không?
3. Giỏ 250.000 đ, áp `GIAM10`. Khách trả bao nhiêu?
4. Giỏ 15.000 đ, áp `BOOKLOVER`. Khách trả bao nhiêu?
5. Giỏ 90.000 đ, áp `GIAM30K` thì chuyện gì xảy ra?
6. Gọi `cancelOrder()` hai lần cho cùng một đơn. Kho được cộng mấy lần?
7. Mở app khi mất mạng. Trang chủ có hiện sách không? Vì sao?
8. Khi có mạng, `getFeaturedBooks()` có thể phát những trạng thái nào, theo thứ tự nào?
9. Nếu gọi `postValue()` hai lần liền nhau trước khi luồng chính kịp xử lý, View nhận mấy giá trị?
10. Sách có 3 đánh giá 5, 5, 4 sao. Cột `rating` lưu bao nhiêu?
11. Người dùng mới không có lịch sử mở trang chủ. Hàm nào tạo danh sách gợi ý?
12. Sách 4.8 sao có độ phù hợp 0.5, người dùng đã mua. Điểm xếp hạng là bao nhiêu?
13. Admin sửa giá sách từ 100.000 đ thành 120.000 đ. Đơn cũ và giỏ hàng đang có sách đó hiện giá nào?
14. Admin khóa tài khoản đang đăng nhập trên máy khách. Khách có bị đẩy ra ngay không?
15. Tăng `DATABASE_VERSION` từ 4 lên 5 mà không sửa gì khác. Giỏ hàng của khách ra sao?
16. Từ khóa tìm kiếm để trống và không chọn bộ lọc. Câu SQL cuối cùng có những điều kiện nào?
17. Bỏ dòng `setTransactionSuccessful()` trong `createOrder()`. Người dùng thấy gì và dữ liệu ra sao?
18. Đổi `diskIO().execute(...)` thành gọi trực tiếp trên luồng chính. App còn chạy không?

### 4.2. Đáp án

1. Một dòng, số lượng 5.
2. Không có dòng mới và giỏ không bị xóa, vì transaction được hoàn tác. App báo sách không đủ số lượng.
3. 225.000 đ.
4. 0 đ. `Math.min` giới hạn mức giảm bằng tiền hàng là 15.000 đ.
5. Báo lỗi đơn tối thiểu 100.000 đ, `return` nên không giảm.
6. Một lần. Lần hai thấy trạng thái đã hủy nên trả về sớm.
7. Có, vì đọc SQLite trước. Lần tải Firestore thất bại được bỏ qua.
8. `LOADING`, `SUCCESS` với dữ liệu trên máy, rồi `SUCCESS` với dữ liệu đã đồng bộ. Lần thứ ba chỉ có khi collection `books` không rỗng.
9. Một, là giá trị cuối cùng. `postValue()` chỉ giữ giá trị mới nhất đang chờ.
10. 4.7 (trung bình 4.667, làm tròn một chữ số).
11. `getPopularAndTopRatedFallback()` tại [`RecommenderEngine.java:281`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L281).
12. 4.8 + 2 × 0.5 − 2 = 3.8.
13. Đơn cũ giữ 100.000 đ vì lưu trong `order_items`. Giỏ hiện 120.000 đ khi tải lại, vì lấy giá từ `books`.
14. Không. `isActive` chỉ được kiểm tra lúc đăng nhập.
15. Mất. `onUpgrade()` tại [`DatabaseHelper.java:1754`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1754) xóa hết bảng rồi tạo lại với dữ liệu mẫu.
16. Chỉ có `b.is_active = 1` và sắp xếp `b.id DESC`.
17. App vẫn báo đặt hàng thành công và đẩy đơn lên Firestore, nhưng SQLite bị hoàn tác: không có đơn, kho không trừ, giỏ còn nguyên. Đây là lỗi khó phát hiện vì không có thông báo.
18. Chạy được với dữ liệu nhỏ vì SQLite không cấm luồng chính, nhưng giao diện có thể giật và gây ANR khi truy vấn lâu.

## 5. Bảng tra nhanh khi thầy cô bảo "mở code ra xem"

| Được hỏi về | Mở |
|---|---|
| Tạo bảng | `onCreate()` tại [`DatabaseHelper.java:118`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L118) |
| Dữ liệu mẫu | `ensureRichSampleData()` tại [`DatabaseHelper.java:398`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L398) |
| Kiến trúc MVVM | [`HomeFragment.java:139`](../app/src/main/java/com/example/book_selling_app/HomeFragment.java#L139), [`HomeViewModel.java:28`](../app/src/main/java/com/example/book_selling_app/viewmodels/HomeViewModel.java#L28), [`BookRepository.java:57`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L57) |
| Đăng nhập | `login()` tại [`AuthRepository.java:37`](../app/src/main/java/com/example/book_selling_app/repositories/AuthRepository.java#L37) |
| Phân quyền | [`LoginActivity.java:93`](../app/src/main/java/com/example/book_selling_app/LoginActivity.java#L93), [`SplashActivity.java:28`](../app/src/main/java/com/example/book_selling_app/SplashActivity.java#L28) |
| Giỏ hàng | `addToCart()` tại [`CartRepository.java:71`](../app/src/main/java/com/example/book_selling_app/repositories/CartRepository.java#L71) |
| Transaction, trừ kho | `createOrder()` tại [`OrderRepository.java:40`](../app/src/main/java/com/example/book_selling_app/repositories/OrderRepository.java#L40) |
| Hoàn kho | `cancelOrder()` tại [`DatabaseHelper.java:1079`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L1079) |
| Voucher | `applyVoucher()` tại [`CheckoutActivity.java:112`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L112) |
| Mã QR | `showQrPaymentDialog()` tại [`CheckoutActivity.java:247`](../app/src/main/java/com/example/book_selling_app/CheckoutActivity.java#L247) |
| Câu SQL tìm kiếm | `searchBooks()` tại [`DatabaseHelper.java:878`](../app/src/main/java/com/example/book_selling_app/database/DatabaseHelper.java#L878) |
| Thời gian thực | `listenMessages()` tại [`ChatRepository.java:102`](../app/src/main/java/com/example/book_selling_app/repositories/ChatRepository.java#L102) |
| Thông báo | `showOrderStatusNotification()` tại [`OrderNotificationHelper.java:45`](../app/src/main/java/com/example/book_selling_app/utils/OrderNotificationHelper.java#L45) |
| Biểu đồ | `setupBarChart()` tại [`AdminDashboardActivity.java:73`](../app/src/main/java/com/example/book_selling_app/AdminDashboardActivity.java#L73) |
| Gợi ý sách | `getPersonalizedRecommendations()` tại [`RecommenderEngine.java:37`](../app/src/main/java/com/example/book_selling_app/recommendation/RecommenderEngine.java#L37) |
| Đồng bộ mạng | `fetchBooksFromFirestore()` tại [`BookRepository.java:208`](../app/src/main/java/com/example/book_selling_app/repositories/BookRepository.java#L208) |
