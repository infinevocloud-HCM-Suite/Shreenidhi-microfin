package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.customers.api.CustomerApplicationRow;
import com.shreenidhi.microfin.business.customers.api.CustomerGuaranteeRow;
import java.util.List;

/**
 * Port owned by {@code business.customers} and implemented by {@code business.applications} (T-34)
 * so customer profile reads applications and guarantees without a package cycle.
 */
public interface CustomerApplicationsPort {

    List<CustomerApplicationRow> applicationsOf(Long customerId);

    List<CustomerGuaranteeRow> guaranteesOf(String aadhaar);
}
