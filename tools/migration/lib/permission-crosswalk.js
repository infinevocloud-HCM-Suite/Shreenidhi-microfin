/**
 * Explicit versioned crosswalk from legacy `sn_legacy.actions.action_name`
 * to target `sn_core.permission.code` + `scope`.
 *
 * Targets that do not yet exist in `sn_core.permission` (from unmerged future
 * tickets) are safely skipped by `03_masters.js` until their Flyway migration lands.
 */

const ACTION_CROSSWALK = {
  // Dashboard / Home
  'dashboard': [{ code: 'home.view', scope: 'ALL' }],
  'agent-dashboard': [{ code: 'home.view', scope: 'ALL' }],
  'group-dashboard': [{ code: 'home.view', scope: 'ALL' }],

  // Roles & Permissions (T-03 / T-24)
  'role-management': [{ code: 'role.view', scope: 'ALL' }, { code: 'permission.view', scope: 'ALL' }],
  'view-role': [{ code: 'role.view', scope: 'ALL' }, { code: 'permission.view', scope: 'ALL' }],
  'create-role': [{ code: 'role.view', scope: 'ALL' }, { code: 'role.edit', scope: 'ALL' }, { code: 'permission.view', scope: 'ALL' }],
  'update-role': [{ code: 'role.view', scope: 'ALL' }, { code: 'role.edit', scope: 'ALL' }, { code: 'permission.view', scope: 'ALL' }],

  // Users (T-01 / T-04 / T-24)
  'user-management': [{ code: 'user.view', scope: 'BRANCH' }],
  'view-user': [{ code: 'user.view', scope: 'BRANCH' }],
  'register-new-user': [{ code: 'user.view', scope: 'BRANCH' }, { code: 'user.edit', scope: 'BRANCH' }],
  // No user.password.reset here: legacy "update-user" only edits a user (T-45 rule 13: never grant more).
  'update-user': [{ code: 'user.view', scope: 'BRANCH' }, { code: 'user.edit', scope: 'BRANCH' }],
  'delete-user': [{ code: 'user.deactivate', scope: 'BRANCH' }],

  // Settings (T-32)
  'loan-settings': [
    { code: 'settings.view', scope: 'ALL' },
    { code: 'settings.product.edit', scope: 'ALL' },
    { code: 'settings.app.edit', scope: 'ALL' },
    { code: 'settings.calendar.edit', scope: 'ALL' },
    { code: 'settings.lookup.edit', scope: 'ALL' },
    { code: 'settings.history.view', scope: 'ALL' },
    { code: 'product.read', scope: 'ALL' },
    { code: 'lookup.read', scope: 'ALL' }
  ],

  // Locations (T-23 — applies once T-23 seeds permission rows)
  'state-management': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.read', scope: 'ALL' }],
  'add-new-state': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.edit', scope: 'ALL' }],
  'update-state': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.edit', scope: 'ALL' }],
  'region-management': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.read', scope: 'ALL' }],
  'add-new-region': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.edit', scope: 'ALL' }],
  'update-region': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.edit', scope: 'ALL' }],
  'branch-management': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.read', scope: 'ALL' }],
  'add-new-branch': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.edit', scope: 'ALL' }],
  'update-branch': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.edit', scope: 'ALL' }],
  'business-branch-management': [{ code: 'location.view', scope: 'ALL' }, { code: 'location.edit', scope: 'ALL' }, { code: 'location.read', scope: 'ALL' }],

  // Pipeline stages (T-47)
  'loan-application': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.history.view', scope: 'BRANCH' }, { code: 'pipeline.apply.act', scope: 'BRANCH' }],
  'member-loan-application': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.history.view', scope: 'BRANCH' }, { code: 'pipeline.apply.act', scope: 'BRANCH' }],
  'document-verification': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.documents.act', scope: 'BRANCH' }],
  'member-loan-document-verification': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.documents.act', scope: 'BRANCH' }],
  'televerification': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.tele_verification.act', scope: 'BRANCH' }],
  'member-loan-televerification': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.tele_verification.act', scope: 'BRANCH' }],
  'processing-fee': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.fee.act', scope: 'BRANCH' }],
  'member-loan-processing-fee': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.fee.act', scope: 'BRANCH' }],
  'shop-verification': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.shop_verification.act', scope: 'BRANCH' }],
  'disbursement': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.disbursement.act', scope: 'BRANCH' }],
  'member-loan-disbursement': [{ code: 'pipeline.stage.view', scope: 'BRANCH' }, { code: 'pipeline.disbursement.act', scope: 'BRANCH' }],

  // Collections & Ledger (T-08 / T-09)
  'collections': [{ code: 'collection.view', scope: 'BRANCH' }, { code: 'collection.record', scope: 'BRANCH' }],
  'agent-collection': [{ code: 'collection.view', scope: 'OWN' }, { code: 'collection.record', scope: 'OWN' }],
  'member-loan-collection': [{ code: 'collection.view', scope: 'BRANCH' }, { code: 'collection.record', scope: 'BRANCH' }],
  'emi-calculator': [{ code: 'loan.quote', scope: 'ALL' }]
};

function normalizeActionKey(actionName) {
  return String(actionName || '')
    .trim()
    .toLowerCase()
    .replace(/[_\s]+/g, '-');
}

function resolveCrosswalk(actionName) {
  const key = normalizeActionKey(actionName);
  return ACTION_CROSSWALK[key] || null;
}

module.exports = {
  ACTION_CROSSWALK,
  normalizeActionKey,
  resolveCrosswalk
};
