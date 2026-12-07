package com.shreenidhi.microfin_arch_fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Negative fixture verifying ArchUnit rejects entities that omit {@code @Table(catalog = ...)}.
 * Kept outside {@code com.shreenidhi.microfin} so {@code @SpringBootTest} entity scanning does not load it.
 */
@Entity
@Table(name = "loan_account")
public class MissingCatalogEntityFixture {

    @Id
    private Long id;
}
