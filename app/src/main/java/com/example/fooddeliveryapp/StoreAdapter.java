package com.example.fooddeliveryapp; // ή com.example.fooddeliveryapp.adapters

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import java.util.Locale;

import dto.Store;
public class StoreAdapter extends RecyclerView.Adapter<StoreAdapter.StoreViewHolder> {

    private List<Store> storeList;
    private OnStoreClickListener onStoreClickListener;

    public StoreAdapter(List<Store> storeList, OnStoreClickListener listener) {
        this.storeList = storeList;
        this.onStoreClickListener = listener;
    }

    @NonNull
    @Override
    public StoreViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View itemView = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.list_item_store, parent, false);
        return new StoreViewHolder(itemView);
    }

    @Override
    public void onBindViewHolder(@NonNull StoreViewHolder holder, int position) {
        Store currentStore = storeList.get(position);

        holder.textViewStoreName.setText(currentStore.getStoreName());
        holder.textViewStoreCategory.setText(currentStore.getFoodCategory());

        String ratingText = String.format(Locale.getDefault(), "%.1f (%d votes)",
                (float) currentStore.getStars(),
                currentStore.getNoOfVotes());
        holder.textViewStoreRating.setText(ratingText);

        if (currentStore.getPriceCategory() != null && !currentStore.getPriceCategory().isEmpty()) {
            holder.textViewStorePriceCategory.setText(currentStore.getPriceCategory());
            holder.textViewStorePriceCategory.setVisibility(View.VISIBLE);
        } else {
            holder.textViewStorePriceCategory.setVisibility(View.GONE);
        }

        holder.itemView.setOnClickListener(view -> {
            if (onStoreClickListener != null) {
                onStoreClickListener.onStoreClicked(currentStore);
            }
        });
    }

    @Override
    public int getItemCount() {
        return storeList == null ? 0 : storeList.size();
    }

    public void updateStores(List<Store> newStores) {
        this.storeList.clear();
        if (newStores != null) {
            this.storeList.addAll(newStores);
        }
        notifyDataSetChanged();
    }


    static class StoreViewHolder extends RecyclerView.ViewHolder {
        TextView textViewStoreName;
        TextView textViewStoreCategory;
        TextView textViewStoreRating;
        TextView textViewStorePriceCategory;
        ImageView imageViewStarIcon;

        StoreViewHolder(View itemView) {
            super(itemView);
            textViewStoreName = itemView.findViewById(R.id.textViewStoreName);
            textViewStoreCategory = itemView.findViewById(R.id.textViewStoreCategory);

            textViewStoreRating = itemView.findViewById(R.id.textViewStoreRating);
            textViewStorePriceCategory = itemView.findViewById(R.id.textViewStorePriceCategory);
        }
    }
}