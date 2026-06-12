package com.example.application.adapter;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.application.R;
import com.example.application.model.TelemetryRecord;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * RecyclerView adapter for the HistoryLogActivity.
 * Renders each TelemetryRecord as a row showing timestamp, pH, TDS, EC and status.
 */
public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.HistoryViewHolder> {

    private final List<TelemetryRecord> records = new ArrayList<>();
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US);

    // Dynamic thresholds – can be updated from station settings
    private double minPh  = TelemetryRecord.DEFAULT_MIN_PH;
    private double maxPh  = TelemetryRecord.DEFAULT_MAX_PH;
    private int    minTds = TelemetryRecord.DEFAULT_MIN_TDS;
    private int    maxTds = TelemetryRecord.DEFAULT_MAX_TDS;
    private double minEc  = TelemetryRecord.DEFAULT_MIN_EC;
    private double maxEc  = TelemetryRecord.DEFAULT_MAX_EC;

    public HistoryAdapter(List<TelemetryRecord> initialRecords) {
        if (initialRecords != null) {
            records.addAll(initialRecords);
        }
    }

    /** Replace the dataset and refresh the RecyclerView. */
    public void updateData(List<TelemetryRecord> newRecords) {
        records.clear();
        if (newRecords != null) {
            records.addAll(newRecords);
        }
        notifyDataSetChanged();
    }

    /** Update threshold boundaries (called after station settings are loaded). */
    public void setThresholds(double minPh, double maxPh,
                               int minTds, int maxTds,
                               double minEc, double maxEc) {
        this.minPh  = minPh;
        this.maxPh  = maxPh;
        this.minTds = minTds;
        this.maxTds = maxTds;
        this.minEc  = minEc;
        this.maxEc  = maxEc;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public HistoryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_telemetry_log, parent, false);
        return new HistoryViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull HistoryViewHolder holder, int position) {
        TelemetryRecord record = records.get(position);

        // Timestamp
        long msTime = record.getTimestamp();
        if (msTime > 0 && msTime < 100000000000L) {
            msTime = msTime * 1000L;
        }
        String formattedDate = msTime > 0
                ? dateFormat.format(new Date(msTime))
                : "N/A";
        holder.tvTimestamp.setText(formattedDate);

        // pH
        holder.tvPhLog.setText(String.format(Locale.US, "%.2f", record.getPh()));

        // TDS
        holder.tvTdsLog.setText(String.valueOf(record.getTds()));

        // EC
        holder.tvEcLog.setText(String.format(Locale.US, "%.1f", record.getEc()));

        // Status badge — ALERT: white text on solid red | SAFE: white text on deep teal
        boolean critical = record.isCritical(minPh, maxPh, minTds, maxTds, minEc, maxEc);
        if (critical) {
            holder.tvStatusLog.setText("ALERT");
            holder.tvStatusLog.setTextColor(Color.WHITE);
            holder.tvStatusLog.setBackgroundColor(Color.parseColor("#FF3B30")); // Neon coral red
        } else {
            holder.tvStatusLog.setText("SAFE");
            holder.tvStatusLog.setTextColor(Color.WHITE);
            holder.tvStatusLog.setBackgroundColor(Color.parseColor("#007A80")); // Deep teal
        }
    }

    @Override
    public int getItemCount() {
        return records.size();
    }

    // ── ViewHolder ──────────────────────────────────────────────────────────────
    static class HistoryViewHolder extends RecyclerView.ViewHolder {
        final TextView tvTimestamp;
        final TextView tvPhLog;
        final TextView tvTdsLog;
        final TextView tvEcLog;
        final TextView tvStatusLog;

        HistoryViewHolder(@NonNull View itemView) {
            super(itemView);
            tvTimestamp = itemView.findViewById(R.id.tvTimestamp);
            tvPhLog     = itemView.findViewById(R.id.tvPhLog);
            tvTdsLog    = itemView.findViewById(R.id.tvTdsLog);
            tvEcLog     = itemView.findViewById(R.id.tvEcLog);
            tvStatusLog = itemView.findViewById(R.id.tvStatusLog);
        }
    }
}
