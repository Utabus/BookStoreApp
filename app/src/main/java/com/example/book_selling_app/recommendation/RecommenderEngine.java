package com.example.book_selling_app.recommendation;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.book_selling_app.database.DatabaseHelper;
import com.example.book_selling_app.models.Book;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RecommenderEngine {

    private static class ScoredBook implements Comparable<ScoredBook> {
        final Book book;
        final double score;
        final String reason;

        ScoredBook(Book book, double score, String reason) {
            this.book = book;
            this.score = score;
            this.reason = reason;
        }

        @Override
        public int compareTo(ScoredBook other) {
            return Double.compare(other.score, this.score);
        }
    }

    public static List<Book> getPersonalizedRecommendations(Context context, int userId, int limit) {
        DatabaseHelper dbHelper = new DatabaseHelper(context.getApplicationContext());
        SQLiteDatabase db = dbHelper.getReadableDatabase();

        List<Book> allActiveBooks = dbHelper.getAllBooks(true);
        if (allActiveBooks == null || allActiveBooks.isEmpty()) {
            return new ArrayList<>();
        }

        if (userId <= 0) {
            return getPopularAndTopRatedFallback(context, limit);
        }

        Map<Integer, Double> categoryWeights = new HashMap<>();
        Map<String, Double> authorWeights = new HashMap<>();
        Set<Integer> purchasedBookIds = new HashSet<>();
        double totalPricePurchased = 0;
        int totalInteractions = 0;

        String orderQuery = "SELECT DISTINCT oi.book_id, b.category_id, b.author, b.price "
                + "FROM " + DatabaseHelper.TABLE_ORDER_ITEMS + " oi "
                + "JOIN " + DatabaseHelper.TABLE_ORDERS + " o ON oi.order_id = o.id "
                + "JOIN " + DatabaseHelper.TABLE_BOOKS + " b ON oi.book_id = b.id "
                + "WHERE o.user_id = ? AND o.status != 'CANCELLED'";
        Cursor cOrders = db.rawQuery(orderQuery, new String[]{String.valueOf(userId)});
        if (cOrders != null && cOrders.moveToFirst()) {
            do {
                int bId = cOrders.getInt(0);
                int catId = cOrders.getInt(1);
                String author = cOrders.getString(2);
                double price = cOrders.getDouble(3);

                purchasedBookIds.add(bId);
                categoryWeights.put(catId, categoryWeights.getOrDefault(catId, 0.0) + 3.0);
                if (author != null && !author.isEmpty()) {
                    authorWeights.put(author, authorWeights.getOrDefault(author, 0.0) + 3.0);
                }
                totalPricePurchased += price;
                totalInteractions++;
            } while (cOrders.moveToNext());
            cOrders.close();
        }

        String favQuery = "SELECT f.book_id, b.category_id, b.author, b.price "
                + "FROM " + DatabaseHelper.TABLE_FAVORITES + " f "
                + "JOIN " + DatabaseHelper.TABLE_BOOKS + " b ON f.book_id = b.id "
                + "WHERE f.user_id = ?";
        Cursor cFav = db.rawQuery(favQuery, new String[]{String.valueOf(userId)});
        if (cFav != null && cFav.moveToFirst()) {
            do {
                int bId = cFav.getInt(0);
                int catId = cFav.getInt(1);
                String author = cFav.getString(2);
                double price = cFav.getDouble(3);

                categoryWeights.put(catId, categoryWeights.getOrDefault(catId, 0.0) + 2.0);
                if (author != null && !author.isEmpty()) {
                    authorWeights.put(author, authorWeights.getOrDefault(author, 0.0) + 2.0);
                }
                totalPricePurchased += price;
                totalInteractions++;
            } while (cFav.moveToNext());
            cFav.close();
        }

        String revQuery = "SELECT r.book_id, b.category_id, b.author, b.price, r.rating "
                + "FROM " + DatabaseHelper.TABLE_REVIEWS + " r "
                + "JOIN " + DatabaseHelper.TABLE_BOOKS + " b ON r.book_id = b.id "
                + "WHERE r.user_id = ? AND r.rating >= 4";
        Cursor cRev = db.rawQuery(revQuery, new String[]{String.valueOf(userId)});
        if (cRev != null && cRev.moveToFirst()) {
            do {
                int catId = cRev.getInt(1);
                String author = cRev.getString(2);
                double price = cRev.getDouble(3);
                double rating = cRev.getDouble(4);

                categoryWeights.put(catId, categoryWeights.getOrDefault(catId, 0.0) + rating);
                if (author != null && !author.isEmpty()) {
                    authorWeights.put(author, authorWeights.getOrDefault(author, 0.0) + rating);
                }
                totalPricePurchased += price;
                totalInteractions++;
            } while (cRev.moveToNext());
            cRev.close();
        }

        if (totalInteractions == 0 || (categoryWeights.isEmpty() && authorWeights.isEmpty())) {
            return getPopularAndTopRatedFallback(context, limit);
        }

        double avgPreferredPrice = totalPricePurchased / totalInteractions;
        double globalMeanRating = 4.5;

        double maxCatW = 0.01;
        for (double w : categoryWeights.values()) {
            if (w > maxCatW) maxCatW = w;
        }

        double maxAuthW = 0.01;
        for (double w : authorWeights.values()) {
            if (w > maxAuthW) maxAuthW = w;
        }

        List<ScoredBook> scoredCandidates = new ArrayList<>();

        for (Book book : allActiveBooks) {
            boolean alreadyBought = purchasedBookIds.contains(book.getId());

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

            String reason;
            if (authScore > 0.4 && book.getAuthor() != null) {
                reason = "💡 Cùng tác giả " + book.getAuthor() + " bạn thích";
            } else if (catScore > 0.2) {
                reason = "💡 Đúng gu thể loại bạn thường đọc";
            } else if (book.getRating() >= 4.8) {
                reason = "⭐ Điểm đánh giá xuất sắc (" + book.getRating() + "★)";
            } else {
                reason = "✨ Gợi ý phù hợp với bạn";
            }

            scoredCandidates.add(new ScoredBook(book, predictedRating, reason));
        }

        Collections.sort(scoredCandidates);

        List<Book> result = new ArrayList<>();
        int count = 0;
        for (ScoredBook sb : scoredCandidates) {
            Book b = sb.book;
            b.setRecommendationReason(sb.reason);
            result.add(b);
            count++;
            if (count >= limit) break;
        }

        return result;
    }

    public static List<Book> getBooksAlsoBought(Context context, int targetBookId, int limit) {
        DatabaseHelper dbHelper = new DatabaseHelper(context.getApplicationContext());
        SQLiteDatabase db = dbHelper.getReadableDatabase();

        List<Integer> orderIds = new ArrayList<>();
        Cursor cTargetOrders = db.rawQuery(
                "SELECT DISTINCT order_id FROM " + DatabaseHelper.TABLE_ORDER_ITEMS + " WHERE book_id = ?",
                new String[]{String.valueOf(targetBookId)});
        if (cTargetOrders != null && cTargetOrders.moveToFirst()) {
            do {
                orderIds.add(cTargetOrders.getInt(0));
            } while (cTargetOrders.moveToNext());
            cTargetOrders.close();
        }

        Map<Integer, Integer> coOccurrenceCounts = new HashMap<>();

        if (!orderIds.isEmpty()) {
            StringBuilder inClause = new StringBuilder();
            for (int i = 0; i < orderIds.size(); i++) {
                inClause.append(orderIds.get(i));
                if (i < orderIds.size() - 1) inClause.append(",");
            }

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

        List<Book> allActiveBooks = dbHelper.getAllBooks(true);
        Map<Integer, Book> bookMap = new HashMap<>();
        Book targetBook = null;
        for (Book b : allActiveBooks) {
            bookMap.put(b.getId(), b);
            if (b.getId() == targetBookId) {
                targetBook = b;
            }
        }

        List<Book> results = new ArrayList<>();
        Set<Integer> addedIds = new HashSet<>();
        addedIds.add(targetBookId);

        for (Map.Entry<Integer, Integer> entry : coOccurrenceCounts.entrySet()) {
            int candidateId = entry.getKey();
            if (bookMap.containsKey(candidateId) && !addedIds.contains(candidateId)) {
                Book candidate = bookMap.get(candidateId);
                candidate.setRecommendationReason("👥 Độc giả thường mua kèm");
                results.add(candidate);
                addedIds.add(candidateId);
                if (results.size() >= limit) return results;
            }
        }

        if (targetBook != null && results.size() < limit) {
            for (Book b : allActiveBooks) {
                if (!addedIds.contains(b.getId()) && b.getCategoryId() == targetBook.getCategoryId()) {
                    b.setRecommendationReason("📖 Cùng thể loại nên đọc kèm");
                    results.add(b);
                    addedIds.add(b.getId());
                    if (results.size() >= limit) break;
                }
            }
        }

        if (results.size() < limit) {
            for (Book b : allActiveBooks) {
                if (!addedIds.contains(b.getId())) {
                    b.setRecommendationReason("✨ Đề xuất bổ sung cho bạn");
                    results.add(b);
                    addedIds.add(b.getId());
                    if (results.size() >= limit) break;
                }
            }
        }

        return results;
    }

    public static List<Book> getPopularAndTopRatedFallback(Context context, int limit) {
        DatabaseHelper dbHelper = new DatabaseHelper(context.getApplicationContext());
        List<Book> allBooks = dbHelper.getAllBooks(true);
        if (allBooks == null || allBooks.isEmpty()) {
            return new ArrayList<>();
        }

        Collections.sort(allBooks, (b1, b2) -> {
            int cmpRating = Double.compare(b2.getRating(), b1.getRating());
            if (cmpRating != 0) return cmpRating;
            return Integer.compare(b2.getReviewCount(), b1.getReviewCount());
        });

        List<Book> fallback = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, allBooks.size()); i++) {
            Book b = allBooks.get(i);
            b.setRecommendationReason("🔥 Sách thịnh hành được yêu thích");
            fallback.add(b);
        }
        return fallback;
    }
}
