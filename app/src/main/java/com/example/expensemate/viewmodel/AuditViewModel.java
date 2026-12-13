package com.example.expensemate.viewmodel;

import android.app.Application;

import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.example.expensemate.AppServices;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.domain.AuditService;

import java.util.List;
import java.util.Objects;

/** The audit log screen's entries, for the table and text it is filtered to. */
public class AuditViewModel extends AndroidViewModel {
    private final AuditService audit;
    private final MutableLiveData<String[]> filter = new MutableLiveData<>(new String[] { null, null });
    private final LiveData<List<AuditEntry>> entries;

    public AuditViewModel(Application application) {
        super(application);
        audit = AppServices.get(application).audit();
        entries = Transformations.switchMap(filter, f -> audit.entries(f[0], f[1]));
    }

    public LiveData<List<AuditEntry>> getEntries() {
        return entries;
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
}
