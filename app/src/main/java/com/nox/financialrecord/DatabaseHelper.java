package com.nox.financialrecord;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DatabaseHelper extends SQLiteOpenHelper {

    public static final String DB_NAME = "nox_financial_record.db";
    public static final int DB_VERSION = 2;

    public static final String TABLE_TX = "transactions";
    public static final String COL_ID = "id";
    public static final String COL_WALLET = "wallet"; // CURRENT, MY, SAVINGS
    public static final String COL_TYPE = "type";     // ADD, SPEND, TRANSFER
    public static final String COL_AMOUNT = "amount";
    public static final String COL_DESC = "description";
    public static final String COL_TIMESTAMP = "timestamp_millis";
    public static final String COL_FLOW = "flow_info"; // Paise kahan se aaye / kahan gaye

    public static class TxItem {
        public final long id;
        public final String wallet;
        public final String type;
        public final double amount;
        public final String description;
        public final long timestampMillis;
        public final String flowInfo;

        public TxItem(
                long id,
                String wallet,
                String type,
                double amount,
                String description,
                long timestampMillis,
                String flowInfo
        ) {
            this.id = id;
            this.wallet = wallet;
            this.type = type;
            this.amount = amount;
            this.description = description;
            this.timestampMillis = timestampMillis;
            this.flowInfo = flowInfo;
        }
    }

    public static class PeriodSummary {
        public final String periodKey;
        public final double added;
        public final double spent;

        public PeriodSummary(String periodKey, double added, double spent) {
            this.periodKey = periodKey;
            this.added = added;
            this.spent = spent;
        }
    }

    public DatabaseHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String sql = "CREATE TABLE " + TABLE_TX + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_WALLET + " TEXT NOT NULL, "
                + COL_TYPE + " TEXT NOT NULL, "
                + COL_AMOUNT + " REAL NOT NULL, "
                + COL_DESC + " TEXT NOT NULL, "
                + COL_TIMESTAMP + " INTEGER NOT NULL, "
                + COL_FLOW + " TEXT"
                + ")";
        db.execSQL(sql);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_TX);
        onCreate(db);
    }

    public long insertTransaction(
            String wallet,
            String type,
            double amount,
            String description,
            long timestampMillis,
            String flowInfo
    ) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put(COL_WALLET, wallet);
        cv.put(COL_TYPE, type);
        cv.put(COL_AMOUNT, amount);
        cv.put(COL_DESC, description);
        cv.put(COL_TIMESTAMP, timestampMillis > 0L ? timestampMillis : System.currentTimeMillis());
        cv.put(COL_FLOW, flowInfo != null ? flowInfo : "");
        return db.insert(TABLE_TX, null, cv);
    }

    public boolean updateTransaction(long id, double amount, String description) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put(COL_AMOUNT, amount);
        cv.put(COL_DESC, description);
        return db.update(TABLE_TX, cv, COL_ID + "=?", new String[]{String.valueOf(id)}) > 0;
    }

    public boolean deleteTransaction(long id) {
        SQLiteDatabase db = getWritableDatabase();
        return db.delete(TABLE_TX, COL_ID + "=?", new String[]{String.valueOf(id)}) > 0;
    }

    public List<TxItem> getAllTransactions() {
        List<TxItem> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(
                TABLE_TX,
                null,
                null,
                null,
                null,
                null,
                COL_TIMESTAMP + " DESC, " + COL_ID + " DESC"
        );
        try {
            if (c != null && c.moveToFirst()) {
                int idxId = c.getColumnIndexOrThrow(COL_ID);
                int idxWallet = c.getColumnIndexOrThrow(COL_WALLET);
                int idxType = c.getColumnIndexOrThrow(COL_TYPE);
                int idxAmount = c.getColumnIndexOrThrow(COL_AMOUNT);
                int idxDesc = c.getColumnIndexOrThrow(COL_DESC);
                int idxTs = c.getColumnIndexOrThrow(COL_TIMESTAMP);
                int idxFlow = c.getColumnIndexOrThrow(COL_FLOW);

                do {
                    list.add(new TxItem(
                            c.getLong(idxId),
                            c.getString(idxWallet),
                            c.getString(idxType),
                            c.getDouble(idxAmount),
                            c.getString(idxDesc),
                            c.getLong(idxTs),
                            c.getString(idxFlow)
                    ));
                } while (c.moveToNext());
            }
        } finally {
            if (c != null) c.close();
        }
        return list;
    }

    public double getWalletBalance(String wallet) {
        double balance = 0.0;
        for (TxItem item : getAllTransactions()) {
            if (wallet.equalsIgnoreCase(item.wallet)) {
                if ("ADD".equalsIgnoreCase(item.type)) {
                    balance += item.amount;
                } else if ("SPEND".equalsIgnoreCase(item.type) || "TRANSFER".equalsIgnoreCase(item.type)) {
                    balance -= item.amount;
                }
            }
        }
        return balance;
    }

    public List<PeriodSummary> getSummaries(String periodMode) {
        String pattern = "WEEKLY".equalsIgnoreCase(periodMode) ? "yyyy-'W'ww" : "yyyy-MM";
        SimpleDateFormat sdf = new SimpleDateFormat(pattern, Locale.getDefault());
        Map<String, double[]> map = new LinkedHashMap<>();

        for (TxItem item : getAllTransactions()) {
            String key = sdf.format(new Date(item.timestampMillis));
            double[] totals = map.get(key);
            if (totals == null) {
                totals = new double[]{0.0, 0.0}; // [0]=added, [1]=spent
                map.put(key, totals);
            }
            if ("ADD".equalsIgnoreCase(item.type)) {
                totals[0] += item.amount;
            } else if ("SPEND".equalsIgnoreCase(item.type)) {
                totals[1] += item.amount;
            }
        }

        List<PeriodSummary> out = new ArrayList<>();
        for (Map.Entry<String, double[]> entry : map.entrySet()) {
            out.add(new PeriodSummary(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
        }
        return out;
    }
}
