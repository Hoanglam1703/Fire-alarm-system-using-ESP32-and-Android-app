package com.example.apptest;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder> {
    private List<String> deviceNames;
    private List<String> topics;
    private OnDeviceActionListener listener;

    public interface OnDeviceActionListener {
        void onDeviceClick(String deviceName, String topic);
        void onMenuClick(String deviceName, String topic, View view);
    }

    public DeviceAdapter(List<String> deviceNames, List<String> topics, OnDeviceActionListener listener) {
        this.deviceNames = deviceNames;
        this.topics = topics;
        this.listener = listener;
    }

    @NonNull
    @Override
    public DeviceViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_device, parent, false);
        return new DeviceViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull DeviceViewHolder holder, int position) {
        String deviceName = deviceNames.get(position);
        String topic = topics.get(position);

        holder.tvDeviceName.setText(deviceName);
        holder.tvLocation.setText(topic);

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onDeviceClick(deviceName, topic);
            }
        });

        holder.btnMenu.setOnClickListener(v -> {
            if (listener != null) {
                listener.onMenuClick(deviceName, topic, v);
            }
        });
    }

    @Override
    public int getItemCount() {
        return deviceNames.size();
    }

    static class DeviceViewHolder extends RecyclerView.ViewHolder {
        TextView tvDeviceName, tvLocation;
        ImageButton btnMenu;

        DeviceViewHolder(@NonNull View itemView) {
            super(itemView);
            tvDeviceName = itemView.findViewById(R.id.tvDeviceName);
            tvLocation = itemView.findViewById(R.id.tvLocation);
            btnMenu = itemView.findViewById(R.id.btnMenu);
        }
    }
} 