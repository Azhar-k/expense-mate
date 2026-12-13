package com.example.expensemate.viewmodel;

import android.app.Application;

import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.example.expensemate.AppServices;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.domain.AuditService;
import com.example.expensemate.domain.TransactionService;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The audit log screen's entries, for the table and text it is filtered to. */
public class AuditViewModel extends AndroidViewModel {
    private final AuditService audit;
    private final MutableLiveData<String[]> filter = new MutableLiveData<>(new String[] { null, null });
    private final LiveData<List<AuditEntry>> entries;
    private final LiveData<List<Transaction>> transactions;

    public AuditViewModel(Application application) {
        super(application);
        audit = AppServices.get(application).audit();
        TransactionService transactionService = AppServices.get(application).transactions();
        entries = Transformations.switchMap(filter, f -> audit.entries(f[0], f[1]));
        transactions = Transformations.switchMap(entries, list -> transactionService.get(transactionIds(list)));
    }

    public LiveData<List<AuditEntry>> getEntries() {
        return entries;
    }

    /** The transactions the shown entries change or point at, so they can be named. */
    public LiveData<List<Transaction>> getTransactions() {
        return transactions;
    }

    @Nullable
    public String getTable() {
        return Objects.requireNonNull(filter.getValue())[0];
    }

    /** A null table shows every table; a null or blank search matches everything. */
    public void setFilter(@Nullable String table, @Nullable String search) {
        String[] now = filter.getValue();
        if (now == null || !Objects.equals(now[0], table) || !Objects.equals(now[1], search)) {
            filter.setValue(new String[] { table, search });
        }
    }

    static List<Long> transactionIds(List<AuditEntry> entries) {
        Set<Long> ids = new LinkedHashSet<>();
        for (AuditEntry entry : entries) {
            if ("transactions".equals(entry.getTableName())) {
                try {
                    ids.add(Long.parseLong(entry.getRowKey()));
                } catch (NumberFormatException ignored) {
                    // Not a transaction id
                }
            }
            addTransactionId(ids, entry.getOldValues());
            addTransactionId(ids, entry.getNewValues());
        }
        return new ArrayList<>(ids);
    }

    // Receipts and bill months point at a transaction
    private static void addTransactionId(Set<Long> ids, @Nullable String values) {
        if (values == null || !values.contains("transactionId")) {
            return;
        }
        try {
            Object id = new JSONObject(values).opt("transactionId");
            if (id instanceof Number) {
                ids.add(((Number) id).longValue());
            }
        } catch (JSONException ignored) {
            // Nothing to name
        }
    }
}
