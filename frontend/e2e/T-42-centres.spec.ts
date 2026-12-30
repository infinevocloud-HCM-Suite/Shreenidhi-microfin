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
    if (actions.includes('centre.view')) {
      items.push({
        key: 'centres', kind: 'ITEM', labelKey: 'menu.centres', label: 'Centres', path: '/app/group/centres', icon: 'groups', children: [],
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
        id: 9,
        username: 'staff.group',
        displayName: 'Group Staff',
        branches: [{ id: 1, code: 'G01', name: 'Group Branch One' }],
      },
    }),
  );

  await page.route('**/api/me/branches**', (route) =>
    route.fulfill({
      json: {
        scope: 'ALL',
        branches: [{ id: 1, code: 'G01', name: 'Group Branch One', regionId: 1, branchType: 'GROUP' }],
      },
    }),
  );

  const auth = {
    status: 'authenticated',
    accessToken: 'e2e-token',
    user: { id: 9, username: 'staff.group', displayName: 'Group Staff', workspaces: ['GROUP'], branchIds: [1] },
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

test.describe('T-42 Centres', () => {
  test('P1-P4: create centre, manage members/leader, change agent, and size request', async ({ page }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await seedSession(page, [
      'home.view',
      'centre.view',
      'centre.create',
      'centre.edit',
      'centre.members.manage',
      'centre.size.request',
      'centre.size.approve',
    ]);

    let detail = {
      id: 101,
      centreNumber: 'G01/26-27/00001',
      name: 'Vidya Nagar',
      branchId: 1,
      branchName: 'Group Branch One',
      meetingDay: 'SAT',
      meetingTime: '09:00:00',
      meetingPlace: 'Community Hall',
      minMembers: 1,
      maxMembers: 5,
      activeMemberCount: 0,
      currentAgentUserId: 11,
      currentAgentName: 'Agent One',
      status: 'ACTIVE',
      version: 0,
      members: [] as Array<Record<string, unknown>>,
      agentHistory: [
        { id: 1, agentUserId: 11, agentName: 'Agent One', startDate: '2026-12-29', endDate: null as string | null, reason: 'Initial' },
      ],
      sizeRequests: [] as Array<Record<string, unknown>>,
    };

    let createdPayload: Record<string, unknown> | null = null;

    await page.route('**/api/group/centres/eligible-agents**', (route) =>
      route.fulfill({
        json: [
          { id: 11, displayName: 'Agent One' },
          { id: 12, displayName: 'Agent Two' },
        ],
      }),
    );

    await page.route('**/api/group/members**', (route) =>
      route.fulfill({
        json: {
          content: [{ id: 501, memberNumber: 'G01/26-27/00001', name: 'Lakshmi Devi', phone: '9876543210', status: 'ACTIVE' }],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      }),
    );

    await page.route('**/api/group/centres?*', async (route) => {
      await route.fulfill({
        json: {
          content: [detail],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });

    await page.route('**/api/group/centres', async (route) => {
      if (route.request().method() === 'POST') {
        createdPayload = route.request().postDataJSON() as Record<string, unknown>;
        await route.fulfill({ status: 201, json: detail });
        return;
      }
      await route.fulfill({
        json: {
          content: [detail],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        },
      });
    });

    await page.route('**/api/group/centres/101', (route) => route.fulfill({ json: detail }));

    await page.route('**/api/group/centres/101/members', async (route) => {
      detail = {
        ...detail,
        activeMemberCount: 1,
        members: [
          {
            centreMemberId: 1,
            memberId: 501,
            memberNumber: 'G01/26-27/00001',
            fullName: 'Lakshmi Devi',
            phone: '9876543210',
            memberStatus: 'ACTIVE',
            leader: false,
            joinedOn: '2026-12-29',
          },
        ],
      };
      await route.fulfill({ json: detail });
    });

    await page.route('**/api/group/centres/101/members/501/remove', async (route) => {
      detail = {
        ...detail,
        activeMemberCount: 0,
        members: [],
      };
      await route.fulfill({ json: detail });
    });

    await page.route('**/api/group/centres/101/leader', async (route) => {
      detail = {
        ...detail,
        members: detail.members.map((m) => ({ ...m, leader: true })),
      };
      await route.fulfill({ json: detail });
    });

    await page.route('**/api/group/centres/101/agent', async (route) => {
      detail = {
        ...detail,
        currentAgentUserId: 12,
        currentAgentName: 'Agent Two',
        agentHistory: [
          { id: 2, agentUserId: 12, agentName: 'Agent Two', startDate: '2026-12-29', endDate: null, reason: 'Area rotation' },
          { id: 1, agentUserId: 11, agentName: 'Agent One', startDate: '2026-12-29', endDate: '2026-12-29', reason: 'Initial' },
        ],
      };
      await route.fulfill({ json: detail });
    });

    await page.route('**/api/group/centres/101/size-requests', async (route) => {
      const req = {
        id: 71,
        centreId: 101,
        centreNumber: 'G01/26-27/00001',
        centreName: 'Vidya Nagar',
        branchId: 1,
        branchName: 'Group Branch One',
        currentSize: 5,
        requestedSize: 10,
        reason: 'New members joining',
        status: 'PENDING',
        requestedBy: 9,
        requestedByName: 'Group Staff',
        requestedAt: '2026-12-29T10:00:00',
        decidedBy: null,
        decidedByName: null,
        decidedAt: null,
        decisionRemarks: null as string | null,
      };
      detail = { ...detail, sizeRequests: [req] };
      await route.fulfill({ status: 201, json: req });
    });

    await page.route('**/api/group/centre-size-requests/71/approve', async (route) => {
      detail = {
        ...detail,
        maxMembers: 10,
        sizeRequests: detail.sizeRequests.map((r) => ({ ...r, status: 'APPROVED', decisionRemarks: 'Approved' })),
      };
      await route.fulfill({ json: detail.sizeRequests[0] });
    });

    await page.goto('/app/group/centres');
    await expect(page.getByText('Vidya Nagar')).toBeVisible();

    // P1: Create centre
    await page.getByRole('button', { name: 'New Centre' }).click();
    await page.getByRole('dialog').getByLabel('Branch').click();
    await page.getByRole('option', { name: 'Group Branch One' }).click();
    await page.getByLabel('Centre Name').fill('Vidya Nagar');
    await page.getByLabel('Collection Agent').click();
    await page.getByRole('option', { name: 'Agent One' }).click();
    await page.getByRole('button', { name: 'Create' }).click();

    await expect(page).toHaveURL(/\/app\/group\/centres\/101$/);
    expect(createdPayload).not.toBeNull();

    // P2: Add member and set leader
    await page.getByRole('button', { name: 'Add Member' }).click();
    await page.getByLabel('Select Member').click();
    await page.getByRole('option', { name: /Lakshmi Devi/ }).click();
    await page.getByRole('button', { name: 'Add', exact: true }).click();
    await expect(page.getByText('Lakshmi Devi', { exact: true })).toBeVisible();

    await page.getByRole('button', { name: 'Set Leader' }).click();
    await expect(page.getByText('Leader', { exact: true })).toBeVisible();

    await page.getByRole('button', { name: 'Remove' }).click();
    await page.getByRole('dialog').getByLabel('Reason').fill('Moved to another village');
    await page.getByRole('dialog').getByRole('button', { name: 'Remove' }).click();
    await expect(page.getByText('No active members in this centre')).toBeVisible();

    // P3: Change agent and verify history
    await page.getByRole('button', { name: 'Change Agent' }).click();
    await page.getByLabel('New Agent').click();
    await page.getByRole('option', { name: 'Agent Two' }).click();
    await page.getByLabel('Reason').fill('Area rotation');
    await page.getByRole('button', { name: 'Save' }).click();

    await page.getByRole('tab', { name: /Agent History/ }).click();
    await expect(page.getByText('Area rotation')).toBeVisible();

    // P4: Request size increase and approve
    await page.getByRole('button', { name: 'Request Size Increase' }).click();
    await page.getByLabel('Reason').fill('New members joining');
    await page.getByRole('button', { name: 'Submit' }).click();

    await page.getByRole('tab', { name: /Size Requests/ }).click();
    await page.getByRole('button', { name: 'Approve' }).click();
    await expect(page.getByText('0 / 10')).toBeVisible();

    expect(consoleErrors).toEqual([]);
  });

  test('Unauthorized user is redirected away from /app/group/centres', async ({ page }) => {
    await seedSession(page, ['home.view']);
    await page.goto('/app/group/centres');
    await expect(page).toHaveURL(/\/unauthorized|\/app\/home/);
  });
});
