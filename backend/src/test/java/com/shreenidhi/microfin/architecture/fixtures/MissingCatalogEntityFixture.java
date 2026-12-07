package com.shreenidhi.microfin.architecture.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Negative fixture verifying ArchUnit rejects entities that omit {@code @Table(catalog = ...)}. */
@Entity
@Table(name = "loan_account")
public class MissingCatalogEntityFixture {

    @Id
    private Long id;
}
