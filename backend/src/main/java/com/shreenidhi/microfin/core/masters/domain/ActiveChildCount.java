package com.shreenidhi.microfin.core.masters.domain;

/** Grouped child count projection keyed by parent entity id. */
public interface ActiveChildCount {

    Long getParentId();

    long getTotal();
}
