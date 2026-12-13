package com.example.expensemate.data.room;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Category;
import com.example.expensemate.data.CategoryDao;
import com.example.expensemate.data.store.CategoryStore;

import java.util.List;

final class RoomCategoryStore implements CategoryStore {
    private final CategoryDao dao;
    private final AuditTrail audit;

    RoomCategoryStore(CategoryDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public LiveData<List<Category>> observeAll() {
        return dao.getAllCategories();
    }

    @Override
    public LiveData<List<Category>> observeByType(String type) {
        return dao.getCategoriesByType(type);
    }

    @Override
    public long insert(Category category) {
        if (category.getId() != 0) {
            // Replaces the row with that id
            long[] id = new long[1];
            audit.changeRow("categories", category.getId(), () -> id[0] = dao.insertCategory(category));
            return id[0];
        }
        return audit.insert("categories", () -> dao.insertCategory(category));
    }

    @Override
    public void update(Category category) {
        audit.changeRow("categories", category.getId(), () -> dao.updateCategory(category));
    }

    @Override
    public void delete(Category category) {
        audit.changeRow("categories", category.getId(), () -> dao.deleteCategory(category));
    }

    @Override
    public String findDefaultName(String type) {
        return dao.getDefaultName(type);
    }

    @Override
    public List<String> findNames(String type) {
        return dao.getNames(type);
    }

    @Override
    public int lastSortOrder(String type) {
        return dao.lastSortOrder(type);
    }

    @Override
    public void setSortOrder(long id, int sortOrder) {
        audit.changeRow("categories", id, () -> dao.setSortOrder(id, sortOrder));
    }

    @Override
    public void clearDefault(String type) {
        audit.change("categories", "type = ? AND isDefault = 1", new Object[] { type }, () -> dao.clearDefaultCategory(type));
    }

    @Override
    public void setDefault(long id) {
        audit.changeRow("categories", id, () -> dao.markDefaultCategory(id));
    }
}
