import { expect, test } from '@playwright/test';

test.describe('T-40 forgot password and reset password', () => {
  test('P1: login page links to /forgot-password and shows neutral confirmation on submit', async ({
    page,
  }) => {
    await page.route('**/api/auth/forgot-password', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ accepted: true }),
      });
    });

    await page.goto('/login');
    await page.getByRole('link', { name: 'Forgot password?' }).click();
    await expect(page).toHaveURL(/\/forgot-password$/);

    await page.getByLabel('Email address').fill('asha@example.com');
    await page.getByRole('button', { name: 'Send reset link' }).click();

    await expect(
      page.getByText('If an account with that email exists, we have sent a password reset link.'),
    ).toBeVisible();
  });

  test('P2: /reset-password checks confirmation mismatch and succeeds on valid submit', async ({
    page,
  }) => {
    await page.route('**/api/auth/reset-password', async (route) => {
      await route.fulfill({ status: 204 });
    });

    await page.goto('/reset-password?token=valid-token-123');
    await page.getByLabel(/^New password/i).fill('Cedar2026forest');
    await page.getByLabel('Confirm new password').fill('Mismatch2026');
    await page.getByRole('button', { name: 'Reset password' }).click();

    await expect(page.getByText('New password and confirmation do not match.')).toBeVisible();

    await page.getByLabel('Confirm new password').fill('Cedar2026forest');
    await page.getByRole('button', { name: 'Reset password' }).click();

    await expect(
      page.getByText('Your password has been reset. You can now sign in.'),
    ).toBeVisible();
    await expect(page.getByRole('link', { name: 'Go to sign in' })).toBeVisible();
  });

  test('P3: /reset-password shows error and new-link action on expired/invalid token', async ({
    page,
  }) => {
    await page.route('**/api/auth/reset-password', async (route) => {
      await route.fulfill({
        status: 400,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'about:blank',
          title: 'Bad Request',
          status: 400,
          detail: 'This password reset link is invalid or has expired',
          code: 'RESET_TOKEN_INVALID',
        }),
      });
    });

    await page.goto('/reset-password?token=expired-token');
    await page.getByLabel(/^New password/i).fill('Cedar2026forest');
    await page.getByLabel('Confirm new password').fill('Cedar2026forest');
    await page.getByRole('button', { name: 'Reset password' }).click();

    await expect(
      page.getByText('This password reset link is invalid or has expired.'),
    ).toBeVisible();
    await expect(page.getByRole('link', { name: 'Request a new reset link' })).toBeVisible();
  });

  test('P4: /reset-password without a token shows the invalid-link message and never calls the API', async ({
    page,
  }) => {
    let resetCalls = 0;
    await page.route('**/api/auth/reset-password', async (route) => {
      resetCalls += 1;
      await route.fulfill({ status: 204 });
    });

    await page.goto('/reset-password');
    await expect(
      page.getByText('This password reset link is invalid or incomplete.'),
    ).toBeVisible();
    await expect(page.getByRole('link', { name: 'Request a new reset link' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Reset password' })).toHaveCount(0);
    expect(resetCalls).toBe(0);

    await page.getByRole('link', { name: 'Request a new reset link' }).click();
    await expect(page).toHaveURL(/\/forgot-password$/);
  });
});
