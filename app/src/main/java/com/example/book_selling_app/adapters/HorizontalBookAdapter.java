package com.example.book_selling_app.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.book_selling_app.R;
import com.example.book_selling_app.databinding.ItemBookHorizontalBinding;
import com.example.book_selling_app.models.Book;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

public class HorizontalBookAdapter extends RecyclerView.Adapter<HorizontalBookAdapter.HorizontalBookViewHolder> {

    public interface OnBookClickListener {
        void onBookClick(Book book);
    }

    private final Context context;
    private List<Book> bookList;
    private final OnBookClickListener listener;
    private final NumberFormat currencyFormatter;

    public HorizontalBookAdapter(Context context, List<Book> bookList, OnBookClickListener listener) {
        this.context = context;
        this.bookList = bookList;
        this.listener = listener;
        this.currencyFormatter = NumberFormat.getInstance(new Locale("vi", "VN"));
    }

    public void updateData(List<Book> newBooks) {
        this.bookList = newBooks;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public HorizontalBookViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemBookHorizontalBinding binding = ItemBookHorizontalBinding.inflate(
                LayoutInflater.from(context), parent, false);
        return new HorizontalBookViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull HorizontalBookViewHolder holder, int position) {
        Book book = bookList.get(position);

        holder.binding.tvBookTitle.setText(book.getTitle());
        holder.binding.tvBookAuthor.setText(book.getAuthor());
        holder.binding.tvRatingScore.setText(String.valueOf(book.getRating()));
        holder.binding.tvReviewCount.setText("(" + book.getReviewCount() + ")");
        holder.binding.tvBookPrice.setText(currencyFormatter.format(book.getPrice()) + " đ");

        // Reason pill (Explainability)
        if (book.getRecommendationReason() != null && !book.getRecommendationReason().isEmpty()) {
            holder.binding.tvRecommendationReason.setText(book.getRecommendationReason());
            holder.binding.tvRecommendationReason.setVisibility(View.VISIBLE);
        } else {
            holder.binding.tvRecommendationReason.setVisibility(View.GONE);
        }

        // Discount badge
        if (book.getDiscount() > 0) {
            holder.binding.tvDiscountBadge.setText("-" + book.getDiscount() + "%");
            holder.binding.tvDiscountBadge.setVisibility(View.VISIBLE);
        } else {
            holder.binding.tvDiscountBadge.setVisibility(View.GONE);
        }

        // Out of stock
        if (book.getStock() <= 0) {
            holder.binding.tvOutOfStockBadge.setVisibility(View.VISIBLE);
        } else {
            holder.binding.tvOutOfStockBadge.setVisibility(View.GONE);
        }

        Glide.with(context)
                .load(book.getImageUrl())
                .placeholder(R.drawable.ic_book)
                .error(R.drawable.ic_book)
                .centerCrop()
                .into(holder.binding.imgBookCover);

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onBookClick(book);
            }
        });
    }

    @Override
    public int getItemCount() {
        return bookList != null ? bookList.size() : 0;
    }

    static class HorizontalBookViewHolder extends RecyclerView.ViewHolder {
        final ItemBookHorizontalBinding binding;

        HorizontalBookViewHolder(ItemBookHorizontalBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
