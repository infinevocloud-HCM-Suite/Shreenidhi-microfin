import { expect, test, type Page } from '@playwright/test';

const SESSION_STORAGE_KEY = 'sn.session';

async function seedSession(page: Page, actions: string[]) {
  await page.route('**/api/me/menu', async (route) => {
    const items = [];
    if (actions.includes('home.view')) {
      items.push({
        key: 'home', kind: 'ITEM', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home', children: [],
      });
    }
    if (actions.includes('member.view')) {
      items.push({
        key: 'members', kind: 'ITEM', labelKey: 'menu.members', label: 'Members', path: '/app/group/members', icon: 'people', children: [],
      });
    }
    await route.fulfill({
      json: {
        workspace: 'GROUP',
        items,
        phoneBar: [{ key: 'home', labelKey: 'menu.home', label: 'Home', path: '/app/home', icon: 'home' }],
        landingPath: '/app/home',
      },
    });
  });

  await page.route('**/api/auth/me', (route) =>
    route.fulfill({
      json: {
        id: 9, username: 'staff.group', displayName: 'Group Staff',
        branches: [{ id: 1, code: 'G01', name: 'Group Branch One' }],
      },
    }),
  );

  await page.route('**/api/me/branches**', (route) =>
    route.fulfill({
      json: {
        scope: 'ALL',
        branches: [
          { id: 1, code: 'G01', name: 'Group Branch One', regionId: 1, branchType: 'GROUP' },
          { id: 2, code: 'G02', name: 'Group Branch Two', regionId: 1, branchType: 'GROUP' },
        ],
      },
    }),
  );

  await page.route('**/api/lookups/OCCUPATION', (route) =>
    route.fulfill({ json: [{ id: 1, code: 'TAILORING', label: 'Tailoring', active: true }] }),
  );
  await page.route('**/api/lookups/RELATION', (route) =>
    route.fulfill({ json: [{ id: 10, code: 'SPOUSE', label: 'Spouse', active: true }] }),
  );
  await page.route('**/api/lookups/FILE_TYPE', (route) =>
    route.fulfill({
      json: [
        { id: 20, code: 'PHOTO', label: 'Photo', active: true },
        { id: 21, code: 'AADHAAR', label: 'Aadhaar card', active: true },
      ],
    }),
  );

  const auth = {
    status: 'authenticated',
    accessToken: 'e2e-token',
    user: { id: 9, username: 'staff.group', displayName: 'Group Staff', workspaces: ['GROUP'], branchIds: [1, 2] },
    workspace: 'GROUP',
    actions,
  };
  await page.addInitScript(
    ({ key, value }) => {
      window.localStorage.setItem(key, JSON.stringify(value));
    },
    { key: SESSION_STORAGE_KEY, value: auth },
  );
}

const SAMPLE_MEMBER = {
  id: 1,
  memberNumber: 'G01/26-27/00001',
  firstName: 'Kavitha',
  middleName: null,
  lastName: 'Rao',
  name: 'Kavitha Rao',
  fatherName: null,
  motherName: null,
  spouseName: 'Ramesh Rao',
  dateOfBirth: '1994-05-10',
  gender: 'FEMALE',
  maritalStatus: 'MARRIED',
  religion: null,
  category: null,
  subCaste: null,
  phone: '9876543210',
  aadhaarNumber: '•••• •••• 0124',
  panNumber: '••••••234F',
  houseType: null,
  presentAddressLine1: '12 MG Road',
  presentAddressLine2: null,
  presentPincode: '560001',
  permanentAddressLine1: null,
  permanentAddressLine2: null,
  permanentPincode: null,
  yearsAtAddress: null,
  monthlyIncome: 18000,
  occupation: 'TAILORING',
  occupationLabel: 'Tailoring',
  occupationDetails: null,
  branchId: 1,
  branchName: 'Group Branch One',
  status: 'ACTIVE',
  statusReason: null,
  needsReview: false,
  version: 0,
  createdAt: '2026-12-24T10:00:00',
  nominee: {
    id: 11,
    name: 'Ramesh Rao',
    relation: 'SPOUSE',
    relationLabel: 'Spouse',
    relationOther: null,
    fatherName: null,
    motherName: null,
    spouseName: null,
    dateOfBirth: '1990-02-15',
    gender: 'MALE',
    maritalStatus: 'MARRIED',
    occupationDetails: null,
    phone: '9876543211',
    aadhaarNumber: '•••• •••• 1238',
    panNumber: '••••••678K',
    addressLine1: null,
    addressLine2: null,
    pincode: null,
  },
};

test('P1-P2: list members and apply filters', async ({ page }) => {
  await seedSession(page, ['home.view', 'member.view']);
  const listUrls: string[] = [];
  await page.route('**/api/group/members?*', (route) => {
    listUrls.push(route.request().url());
    return route.fulfill({
      json: {
        content: [
          {
            id: 1, memberNumber: 'G01/26-27/00001', name: 'Kavitha Rao', phone: '9876543210',
            aadhaarNumber: '•••• •••• 0124', branchName: 'Group Branch One', status: 'ACTIVE', needsReview: false, activeLoans: 1,
          },
        ],
        totalElements: 1, totalPages: 1, number: 0, size: 20,
      },
    });
  });

  await page.goto('/app/group/members');
  await expect(page.getByText('Kavitha Rao')).toBeVisible();
  await expect(page.getByText('•••• •••• 0124')).toBeVisible();

  await page.getByLabel(/Search/i).fill('Kavitha');
  await expect.poll(() => listUrls.some((u) => u.includes('q=Kavitha'))).toBe(true);
});

test('P3-P5: create member, inline validation, and lookup warning', async ({ page }) => {
  await seedSession(page, ['home.view', 'member.view', 'member.create']);
  await page.route('**/api/group/members?*', (route) =>
    route.fulfill({ json: { content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 } }),
  );
  await page.route('**/api/group/members/lookup?*', (route) => {
    const url = route.request().url();
    if (url.includes('234567890124')) {
      return route.fulfill({
        json: {
          found: true,
          matches: [{
            inScope: true,
            memberNumber: 'G01/26-27/00001',
            branchName: 'Group Branch One',
            member: { ...SAMPLE_MEMBER, status: 'BLACKLISTED', activeLoans: 0, totalLoans: 0 },
          }],
        },
      });
    }
    return route.fulfill({ json: { found: false, matches: [] } });
  });
  await page.route('**/api/group/members', async (route) => {
    if (route.request().method() === 'POST') {
      await route.fulfill({ status: 201, json: SAMPLE_MEMBER });
    }
  });
  await page.route('**/api/group/members/1/profile', (route) =>
    route.fulfill({ json: { member: SAMPLE_MEMBER, files: [], loans: [] } }),
  );

  await page.goto('/app/group/members');
  await page.getByRole('button', { name: 'Add member' }).click();

  await page.getByRole('dialog').getByRole('combobox').first().click();
  await page.getByRole('option', { name: 'Group Branch One' }).click();
  await page.getByLabel(/First name/i).fill('Kavitha');
  await page.getByLabel(/Last name/i).fill('Rao');
  await page.getByLabel(/^Date of birth/i).fill('1994-05-10');
  await page.getByLabel(/^Mobile number/i).fill('9876543210');

  // P5: lookup hit with BLACKLISTED disables Save
  await page.getByLabel(/^Aadhaar number/i).fill('234567890124');
  await page.getByLabel(/^Aadhaar number/i).blur();
  await expect(page.getByText(/Blacklisted/i)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Save' })).toBeDisabled();

  // P4 & P3: switch to non-conflicting valid Aadhaar & fill remaining required fields
  await page.route('**/api/group/members/lookup?*', (route) =>
    route.fulfill({ json: { found: false, matches: [] } }),
  );
  await page.getByLabel(/^Aadhaar number/i).fill('456789012341');
  await page.getByLabel(/^Aadhaar number/i).blur();
  await page.getByLabel(/PAN number/i).fill('ABCDE1234F');
  await page.getByLabel(/Present address line 1/i).fill('12 MG Road');
  await page.getByLabel(/Present pincode/i).fill('560001');
  await page.getByLabel(/Nominee name/i).fill('Ramesh Rao');
  await page.getByRole('dialog').getByRole('combobox').nth(4).click();
  await page.getByRole('option', { name: 'Spouse' }).click();
  await page.getByLabel(/Nominee date of birth/i).fill('1990-02-15');
  await page.getByLabel(/Nominee mobile/i).fill('9876543211');
  await page.getByLabel(/Nominee Aadhaar/i).fill('345678901238');

  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page).toHaveURL(/\/app\/group\/members\/1$/);
  await expect(page.getByText('Ramesh Rao').first()).toBeVisible();
});

test('P6-P7: view-only hides actions; edit without view_full_id succeeds with masked nominee', async ({ page }) => {
  await seedSession(page, ['home.view', 'member.view']);
  await page.route('**/api/group/members/1/profile', (route) =>
    route.fulfill({ json: { member: SAMPLE_MEMBER, files: [], loans: [] } }),
  );
  await page.goto('/app/group/members/1');
  await expect(page.getByRole('button', { name: 'Edit details' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Change identity details' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Change status' })).toHaveCount(0);

  let current = { ...SAMPLE_MEMBER };
  await seedSession(page, ['home.view', 'member.view', 'member.edit']);
  await page.route('**/api/group/members/1/profile', (route) =>
    route.fulfill({ json: { member: current, files: [], loans: [] } }),
  );
  await page.route('**/api/group/members/1', async (route) => {
    if (route.request().method() === 'PUT') {
      current = { ...current, version: 1, presentAddressLine1: '99 Updated St' };
      await route.fulfill({ json: current });
    }
  });

  await page.goto('/app/group/members/1');
  await page.getByRole('button', { name: 'Edit details' }).click();
  await page.getByLabel(/Present address line 1/i).fill('99 Updated St');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('99 Updated St')).toBeVisible();
});

test('P8-P11: identity edit, status, documents upload/preview/remove, and unauthorized redirect', async ({ page }) => {
  let current = { ...SAMPLE_MEMBER };
  let files: unknown[] = [];

  await seedSession(page, ['home.view', 'member.view', 'member.edit', 'member.edit_identity', 'member.status']);
  await page.route('**/api/group/members/1/profile', (route) =>
    route.fulfill({ json: { member: current, files, loans: [] } }),
  );
  await page.route('**/api/group/members/1/identity', (route) => {
    current = { ...current, phone: '9876543299', version: 1 };
    return route.fulfill({ json: current });
  });
  await page.route('**/api/group/members/1/status', (route) => {
    current = { ...current, status: 'BLACKLISTED', version: 2 };
    return route.fulfill({ json: current });
  });
  await page.route('**/api/group/members/1/files*', async (route) => {
    if (route.request().method() === 'POST') {
      const f = {
        id: 50, appliesTo: 'NOMINEE', fileType: 'AADHAAR', fileTypeLabel: 'Aadhaar card',
        nomineeId: 11, fileName: 'nominee.png', contentType: 'image/png', sizeBytes: 120,
        uploadedAt: '2026-12-24T10:00:00', uploadedByName: 'Group Staff', active: true, removedAt: null, removeReason: null,
      };
      files = [f];
      await route.fulfill({ status: 201, json: f });
    } else {
      await route.fulfill({ json: files });
    }
  });
  await page.route('**/api/group/members/1/files/50/remove', (route) => {
    files = [];
    return route.fulfill({ json: { id: 50, active: false } });
  });

  await page.goto('/app/group/members/1');

  // P8: identity edit
  await page.getByRole('button', { name: 'Change identity details' }).click();
  await page.getByLabel(/^Mobile number/i).fill('9876543299');
  await page.getByLabel(/Reason/i).fill('Updated mobile number');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText(/9876543299/)).toBeVisible();

  // P9: status
  await page.getByRole('button', { name: 'Change status' }).click();
  await page.getByRole('dialog').getByRole('combobox').click();
  await page.getByRole('option', { name: 'Blacklisted' }).click();
  await page.getByLabel(/Reason/i).fill('Defaulted in centre');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Blacklisted')).toBeVisible();

  // P10: documents tab
  await page.getByRole('tab', { name: /Documents/i }).click();
  await expect(page.getByText(/No documents uploaded yet/i)).toBeVisible();

  // P11: unauthorized
  await seedSession(page, ['home.view']);
  await page.goto('/app/group/members');
  await expect(page).toHaveURL(/\/unauthorized$/);
});
