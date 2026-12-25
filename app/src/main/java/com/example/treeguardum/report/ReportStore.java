package com.example.treeguardum.report;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.*;
import java.util.List;

@Database(entities = ReportStore.Entry.class, version = 1, exportSchema = false)
public abstract class ReportStore extends RoomDatabase {
    @Entity(tableName="outbox", primaryKeys={"owner","id"})
    public static class Entry {
        @NonNull public String owner = "";
        @NonNull public String id = "";
        @NonNull public String payload = "";
        @NonNull public String state = "pending";
        public String error, receipt;
        public long created, captured, retryAt;
    }

    @Dao public interface Rows {
        @Insert void add(Entry entry);
        @Update int update(Entry entry);
        @Query("UPDATE outbox SET state='failed',error='Photo missing. Replace the photo to submit again.' "
                + "WHERE owner=:owner AND id=:id AND state='pending'")
        int missing(String owner, String id);
        @Delete int delete(Entry entry);
        @Query("SELECT * FROM outbox WHERE owner=:owner ORDER BY created DESC")
        LiveData<List<Entry>> watch(String owner);
        @Query("SELECT * FROM outbox WHERE owner=:owner AND id=:id")
        Entry get(String owner, String id);
        @Query("SELECT * FROM outbox") List<Entry> all();
    }
    public abstract Rows rows();
    private static volatile ReportStore instance;
    public static synchronized Rows open(Context context) {
        if (instance == null) instance = Room.databaseBuilder(context.getApplicationContext(),
                ReportStore.class,"treeguard-m2.db").build();
        return instance.rows();
    }
}
