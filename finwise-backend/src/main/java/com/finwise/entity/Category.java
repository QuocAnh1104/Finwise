package com.finwise.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.Arrays;
import java.util.List;

/** Danh mục hệ thống (TX-07), nạp sẵn bằng migration. */
@Getter
@Setter
@Entity
@Table(name = "categories")
public class Category {

    public static final String OTHER = "cat_other";
    public static final String TRANSFER = "cat_transfer";
    public static final String SALARY = "cat_salary";
    public static final String OTHER_INCOME = "cat_income";

    @Id
    private String id;
    @Column(name = "category_key")
    private String key;
    private String name;
    private String icon;
    private String color;
    /** expense | income | transfer */
    private String kind;
    private String plaidPrimary;
    private int sortOrder;

    public List<String> plaidPrimaryList() {
        return plaidPrimary == null || plaidPrimary.isBlank() ? List.of()
                : Arrays.stream(plaidPrimary.split(",")).map(String::trim).toList();
    }
}
