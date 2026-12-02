/**
 * The money ledger used by both loan types: loan_account, loan_installment, loan_charge, loan_receipt,
 * loan_allocation, and the single posting service. The only code allowed to change balances.
 * The same tables exist in {@code sn_business} and {@code sn_group}.
 */
package com.shreenidhi.microfin.ledger;
