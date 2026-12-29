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

const SAMPLE_FILE = {
  id: 50, appliesTo: 'NOMINEE', fileType: 'AADHAAR', fileTypeLabel: 'Aadhaar card',
  nomineeId: 11, fileName: 'nominee.png', contentType: 'image/png', sizeBytes: 120,
  uploadedAt: '2026-12-24T10:00:00', uploadedByName: 'Group Staff', active: true, removedAt: null, removeReason: null,
};

// 1x1 baseline JPEG (same bytes as the T-25 shared upload tests)
const TINY_JPEG_BYTES = Buffer.from(
  '/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA=',
  'base64',
);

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

  // P1: list from the menu with masked Aadhaar, status chip and paging
  await page.goto('/app/home');
  await page.getByText('Members', { exact: true }).first().click();
  await expect(page).toHaveURL(/\/app\/group\/members$/);
  await expect(page.getByText('Kavitha Rao')).toBeVisible();
  await expect(page.getByText('•••• •••• 0124')).toBeVisible();
  await expect(page.getByText('Active', { exact: true })).toBeVisible();
  await expect(page.getByText('1–1 of 1')).toBeVisible();
  await expect.poll(() => listUrls.some((u) => u.includes('page=0') && u.includes('size=20'))).toBe(true);

  // P2: filters arrive from the URL, go out on the request, and the URL keeps them when the search changes
  listUrls.length = 0;
  await page.goto('/app/group/members?branchId=1&status=ACTIVE&needsReview=true');
  await expect(page.getByText('Kavitha Rao')).toBeVisible();
  await expect
    .poll(() => listUrls.some((u) => u.includes('branchId=1') && u.includes('status=ACTIVE') && u.includes('needsReview=true')))
    .toBe(true);
  await page.getByLabel(/Search/i).fill('Kavitha');
  await expect.poll(() => listUrls.some((u) => u.includes('q=Kavitha') && u.includes('status=ACTIVE'))).toBe(true);
  await expect(page).toHaveURL(/q=Kavitha/);
  await expect(page).toHaveURL(/status=ACTIVE/);
  await expect(page).toHaveURL(/branchId=1/);
  await expect(page).toHaveURL(/needsReview=true/);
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
  let postBody: Record<string, unknown> | null = null;
  await page.route('**/api/group/members', async (route) => {
    if (route.request().method() === 'POST') {
      postBody = route.request().postDataJSON() as Record<string, unknown>;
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

  // switch to a non-conflicting valid Aadhaar & fill the remaining required fields
  await page.route('**/api/group/members/lookup?*', (route) =>
    route.fulfill({ json: { found: false, matches: [] } }),
  );
  await page.getByLabel(/^Aadhaar number/i).fill('456789012341');
  await page.getByLabel(/^Aadhaar number/i).blur();
  await expect(page.getByText(/Blacklisted/i)).toHaveCount(0);
  await page.getByLabel(/PAN number/i).fill('ABCDE1234F');
  await page.getByLabel(/Present address line 1/i).fill('12 MG Road');
  await page.getByLabel(/Present pincode/i).fill('560 001');
  await page.getByLabel(/Nominee name/i).fill('Ramesh Rao');
  await page.getByRole('dialog').getByRole('combobox').nth(4).click();
  await page.getByRole('option', { name: 'Spouse' }).click();
  await page.getByLabel(/Nominee date of birth/i).fill('1990-02-15');
  await page.getByLabel(/Nominee mobile/i).fill('9876543211');

  // P4: invalid phone and nominee Aadhaar equal to the member's own -> inline errors, nothing posted
  await page.getByLabel(/^Mobile number/i).fill('12345');
  await page.getByLabel(/Nominee Aadhaar/i).fill('456789012341');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Phone must be 10 digits starting with 6-9')).toBeVisible();
  await expect(page.getByText('Nominee Aadhaar cannot match member Aadhaar')).toBeVisible();
  await expect(page.getByRole('dialog')).toBeVisible();
  expect(postBody).toBeNull();

  // P4: invalid Aadhaar (fails the Verhoeff check) is caught inline too
  await page.getByLabel(/^Aadhaar number/i).fill('123456789012');
  await page.getByLabel(/^Mobile number/i).fill('+91 98765 43210');
  await page.getByLabel(/Nominee Aadhaar/i).fill('345678901238');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Check the Aadhaar number; it is not valid')).toBeVisible();
  expect(postBody).toBeNull();

  // P3: valid values are normalised before POST (phone +91/spaces removed, pincode spaces removed)
  await page.getByLabel(/^Aadhaar number/i).fill('4567 8901 2341');
  await page.getByLabel(/^Aadhaar number/i).blur();
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page).toHaveURL(/\/app\/group\/members\/1$/);
  await expect(page.getByText('Ramesh Rao').first()).toBeVisible();
  expect(postBody).not.toBeNull();
  const body = postBody as unknown as Record<string, unknown> & { nominee: Record<string, unknown> };
  expect(body.branchId).toBe(1);
  expect(body.firstName).toBe('Kavitha');
  expect(body.lastName).toBe('Rao');
  expect(body.dateOfBirth).toBe('1994-05-10');
  expect(body.phone).toBe('9876543210');
  expect(body.aadhaarNumber).toBe('456789012341');
  expect(body.panNumber).toBe('ABCDE1234F');
  expect(body.presentPincode).toBe('560001');
  expect(body.gender).toBeNull();
  expect(body.maritalStatus).toBeNull();
  expect(body.nominee.name).toBe('Ramesh Rao');
  expect(body.nominee.relation).toBe('SPOUSE');
  expect(body.nominee.dateOfBirth).toBe('1990-02-15');
  expect(body.nominee.phone).toBe('9876543211');
  expect(body.nominee.aadhaarNumber).toBe('345678901238');
});

test('P6-P7: view-only hides actions; edit without view_full_id succeeds with masked nominee', async ({ page }) => {
  await seedSession(page, ['home.view', 'member.view']);
  await page.route('**/api/group/members/1/profile', (route) =>
    route.fulfill({ json: { member: SAMPLE_MEMBER, files: [SAMPLE_FILE], loans: [] } }),
  );
  await page.route('**/api/group/members/1/files*', (route) => route.fulfill({ json: [SAMPLE_FILE] }));
  await page.goto('/app/group/members/1');
  await expect(page.getByText('Kavitha Rao').first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Edit details' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Change identity details' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Change status' })).toHaveCount(0);
  // P6: Documents tab shows the file but no Upload or Remove for a view-only user
  await page.getByRole('tab', { name: /Documents/i }).click();
  await expect(page.getByText('nominee.png')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Upload file' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Remove' })).toHaveCount(0);

  let current = { ...SAMPLE_MEMBER };
  let putBody: Record<string, unknown> | null = null;
  await seedSession(page, ['home.view', 'member.view', 'member.edit']);
  await page.route('**/api/group/members/1/profile', (route) =>
    route.fulfill({ json: { member: current, files: [], loans: [] } }),
  );
  await page.route('**/api/group/members/1', async (route) => {
    if (route.request().method() === 'PUT') {
      putBody = route.request().postDataJSON() as Record<string, unknown>;
      current = { ...current, version: 1, presentAddressLine1: '99 Updated St' };
      await route.fulfill({ json: current });
    }
  });

  await page.goto('/app/group/members/1');
  await page.getByRole('button', { name: 'Edit details' }).click();
  // identity fields are read-only in edit mode
  await expect(page.getByLabel(/^Aadhaar number/i)).toBeDisabled();
  await expect(page.getByLabel(/PAN number/i)).toBeDisabled();
  await page.getByLabel(/Present address line 1/i).fill('99 Updated St');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('99 Updated St')).toBeVisible();

  // P7: the PUT body carries no identity fields at all, so masked values can never be re-submitted
  expect(putBody).not.toBeNull();
  const put = putBody as unknown as Record<string, unknown> & { nominee: Record<string, unknown> };
  expect(put.version).toBe(0);
  expect(put.presentAddressLine1).toBe('99 Updated St');
  expect(put.gender).toBe('FEMALE');
  expect(put.maritalStatus).toBe('MARRIED');
  expect(put).not.toHaveProperty('aadhaarNumber');
  expect(put).not.toHaveProperty('panNumber');
  expect(put).not.toHaveProperty('phone');
  expect(put).not.toHaveProperty('firstName');
  expect(put).not.toHaveProperty('dateOfBirth');
  expect(put.nominee.name).toBe('Ramesh Rao');
  expect(put.nominee).not.toHaveProperty('aadhaarNumber');
  expect(put.nominee).not.toHaveProperty('panNumber');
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
  let uploadPostData: string | null = null;
  let removeBody: Record<string, unknown> | null = null;
  await page.route('**/api/group/members/1/files*', async (route) => {
    if (route.request().method() === 'POST') {
      uploadPostData = route.request().postData();
      files = [SAMPLE_FILE];
      await route.fulfill({ status: 201, json: SAMPLE_FILE });
    } else {
      // like the server: removed files only with includeRemoved=true
      const includeRemoved = route.request().url().includes('includeRemoved=true');
      await route.fulfill({ json: includeRemoved ? files : files.filter((f) => (f as { active: boolean }).active) });
    }
  });
  await page.route('**/api/group/members/1/files/50/link', (route) =>
    route.fulfill({
      json: {
        url: '/api/files/view?key=member_document/2026/12/50505050-5050-5050-5050-505050505050.png&exp=9999999999&sig=ok',
        fileName: 'nominee.png',
        contentType: 'image/png',
        expiresAt: '2099-01-01T00:00:00Z',
      },
    }),
  );
  await page.route(/\/api\/files\/view/, (route) =>
    route.fulfill({ status: 200, contentType: 'image/jpeg', body: TINY_JPEG_BYTES }),
  );
  await page.route('**/api/group/members/1/files/50/remove', (route) => {
    removeBody = route.request().postDataJSON() as Record<string, unknown>;
    files = [{ ...SAMPLE_FILE, active: false, removedAt: '2026-12-24T11:00:00', removeReason: 'Blurry scan replaced' }];
    return route.fulfill({ json: files[0] });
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

  // P10: documents tab: upload a NOMINEE Aadhaar scan, preview it, then soft-remove it with a reason
  await page.getByRole('tab', { name: /Documents/i }).click();
  await expect(page.getByText(/No documents uploaded yet/i)).toBeVisible();

  // MUI selects carry no accessible name: first is "Document belongs to", second is "Document type"
  const appliesToSelect = page.getByRole('combobox').nth(0);
  const fileTypeSelect = page.getByRole('combobox').nth(1);
  await expect(appliesToSelect).toHaveText('Member');
  await appliesToSelect.click();
  await page.getByRole('option', { name: 'Nominee' }).click();
  await expect(appliesToSelect).toHaveText('Nominee');
  await fileTypeSelect.click();
  await page.getByRole('option', { name: 'Aadhaar card' }).click();
  await expect(fileTypeSelect).toHaveText('Aadhaar card');
  await page.locator('input[type="file"]').first().setInputFiles({
    name: 'nominee.jpg',
    mimeType: 'image/jpeg',
    buffer: TINY_JPEG_BYTES,
  });
  await expect(page.getByText('nominee.jpg', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Upload file' }).click();
  await expect(page.getByText('Document uploaded')).toBeVisible();
  await expect.poll(() => uploadPostData).not.toBeNull();
  expect(uploadPostData).toContain('name="appliesTo"');
  expect(uploadPostData).toContain('NOMINEE');
  expect(uploadPostData).toContain('name="fileType"');
  expect(uploadPostData).toContain('AADHAAR');
  expect(uploadPostData).toContain('name="file"');
  await expect(page.getByText('nominee.png')).toBeVisible();
  await expect(page.getByText('Nominee', { exact: true }).first()).toBeVisible();

  // preview opens the signed link in the shared document viewer
  await page.getByRole('button', { name: 'View' }).click();
  await expect(page.getByTestId('preview-image')).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.getByTestId('preview-image')).toHaveCount(0);

  // soft remove with reason
  await page.getByRole('button', { name: 'Remove' }).click();
  await page.getByRole('dialog').getByLabel(/Reason/i).fill('Blurry scan replaced');
  await page.getByRole('button', { name: 'Confirm removal' }).click();
  await expect(page.getByText('Document removed')).toBeVisible();
  await expect.poll(() => removeBody).not.toBeNull();
  expect((removeBody as unknown as { reason: string }).reason).toBe('Blurry scan replaced');
  await expect(page.getByText(/No documents uploaded yet/i)).toBeVisible();
  // the removed file is still reachable with the "include removed" switch, marked Removed with its reason
  await page.getByLabel(/removed/i).check();
  await expect(page.getByText('nominee.png')).toBeVisible();
  await expect(page.getByText('Removed', { exact: true })).toBeVisible();
  await expect(page.getByText('Blurry scan replaced')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Remove' })).toHaveCount(0);

  // P11: unauthorized
  await seedSession(page, ['home.view']);
  await page.goto('/app/group/members');
  await expect(page).toHaveURL(/\/unauthorized$/);
});
