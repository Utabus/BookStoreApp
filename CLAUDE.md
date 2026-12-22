# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Native Android bookstore app (Java 11, XML layouts with ViewBinding, minSdk 26 / targetSdk 34), single Gradle module `:app`. UI text, error messages and docs are in Vietnamese; keep new user-facing strings in Vietnamese.

## Commands

```powershell
.\gradlew assembleDebug            # build debug APK
.\gradlew installDebug             # install on a connected device/emulator
.\gradlew lintDebug                # Android lint
.\gradlew testDebugUnitTest        # JVM unit tests (app/src/test)
.\gradlew connectedDebugAndroidTest  # instrumented tests (needs a device)

# Single test class / method
.\gradlew testDebugUnitTest --tests "com.example.book_selling_app.ExampleUnitTest"
.\gradlew testDebugUnitTest --tests "com.example.book_selling_app.ExampleUnitTest.addition_isCorrect"
```

- `gradle.properties` commits a machine-specific `org.gradle.java.home=D:/APP/jbr`. If that path does not exist, every Gradle command fails; override per run with `"-Dorg.gradle.java.home=<path to JDK 17+>"` (AGP 8.7 needs JDK 17) instead of committing another local path.
- The Android SDK location must come from an untracked `local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.
- Only the template example tests exist, so a passing test run says nothing about app behavior.

## Architecture

Activity/Fragment → `AndroidViewModel` → Repository → `DatabaseHelper` (SQLite) + Firestore. There is no DI: ViewModels construct repositories, and each repository constructs its own `DatabaseHelper`. Activities and Fragments sit in the root package; other layers have their own packages.

**Async contract.** Repository methods return a new `LiveData<Resource<T>>` per call (`LOADING`/`SUCCESS`/`ERROR`). SQLite work runs on `AppExecutors.getInstance().diskIO()` and publishes with `postValue`. ViewModels are mostly thin pass-throughs.

**SQLite is what the UI reads; Firestore is synced around it:**
- Synced reads (books, categories, orders, users) emit local data first, then fetch the whole Firestore collection, upsert it through `DatabaseHelper.upsert*FromFirebase`, and emit `SUCCESS` again. Observers must tolerate multiple `SUCCESS` emissions.
- Writes go to SQLite first, then fire-and-forget to Firestore; Firestore failures are not surfaced.
- Cart, favorites, addresses and reviews are SQLite-only. Chat is the reverse: Firestore-only, using snapshot listeners (`ListenerRegistration`) and callbacks instead of `LiveData`.
- Firestore document IDs for books/categories/orders are the local SQLite autoincrement IDs, so separate devices can generate colliding IDs. `users` documents are keyed by Firebase UID and matched to local rows by email.

**Auth and session.** Login tries Firebase Auth, then falls back to the SQLite users table (and registers that local account in Firebase). `SessionManager` (SharedPreferences) holds the *local integer* user ID and role, which the rest of the app uses. `SplashActivity` routes `ADMIN` to `AdminDashboardActivity` and others to `MainActivity`, which hosts the customer Fragments.

**Orders and stock.** `OrderRepository.createOrder` turns the cart into an order in one SQLite transaction (check stock, decrement, clear cart). `DatabaseHelper.cancelOrder` restores stock; `updateOrderStatus` delegates to it for cancellations. Stock changes from orders are not written to the Firestore `books` documents.

**Recommendations.** `RecommenderEngine` is static and computes from SQLite on each call (exposed through `BookRepository`): content-based scoring from orders, favorites and ratings ≥ 4 for Home; order co-occurrence for "also bought" on book detail; top-rated fallback for cold start. It sets `Book.recommendationReason` for the UI. Design rationale is in `BAO_CAO_HE_THONG_GOI_Y_RECOMMENDER_SYSTEM.md`.

## Gotchas

- **Order status has mixed values.** The canonical flow is `PENDING → CONFIRMED → SHIPPING → DELIVERED`, or `CANCELLED`, but `createOrder` stores `"CHỜ XỬ LÝ"`. Detail screens accept both forms, while the admin tab filter and dashboard pending count match `'PENDING'` exactly and so miss newly placed orders. Handle both when reading status.
- **`onUpgrade` drops every table and re-seeds.** Bumping `DATABASE_VERSION` wipes local data, including the SQLite-only data above.
- **Seeding runs on every database open.** `onOpen` calls `ensureRichSampleData`, which re-adds missing sample rows and resets category, author, price and discount of sample books (matched by title). Edits to those fields, or deleting a sample book, do not stick locally.
- **Voucher rules are hardcoded in `CheckoutActivity`** and differ from the README table (e.g. `BOOKLOVER` is a flat 20,000 đ, not 15%).
- **Order notifications are local**, shown on the device where the admin changes the status; there is no FCM.

## Project rules

`BookStore_Technical_Specification_AI_Agent.md` is the original spec, and section 49 has mandatory rules for coding agents. Still applicable: stay on Java and XML (no Kotlin or Compose), add no backend other than Firebase, keep Firebase logic out of adapters, build after changes, and do not silently change business requirements; propose and wait for approval when a change affects business behavior.

The spec predates the current code in places: it says no local database and COD only, but the app relies on SQLite and also offers VietQR transfer.

Demo accounts are listed in `README.md`. The README tells you to `cd Book_selling_app`; that directory does not exist, so run Gradle from the repo root.
