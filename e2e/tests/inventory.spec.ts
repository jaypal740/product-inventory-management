import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const sample = (name: string) =>
  fileURLToPath(new URL(`../../frontend/public/samples/${name}`, import.meta.url));

const table = (page: Page) => page.getByRole('region', { name: 'Products' });
const firstRow = (page: Page) => table(page).locator('tbody tr').first();
const dialog = (page: Page) => page.getByRole('dialog');

async function importFile(
  page: Page,
  file: Parameters<ReturnType<Page['locator']>['setInputFiles']>[0],
) {
  const chooser = page.waitForEvent('filechooser');
  await page.getByRole('button', { name: 'Import data' }).first().click();
  await (await chooser).setFiles(file);
}

async function expectAccessible(page: Page, ignoredRules: string[] = []) {
  const { violations } = await new AxeBuilder({ page }).disableRules(ignoredRules).analyze();
  expect(violations.map(({ id, nodes }) => `${id}: ${nodes.map((n) => n.target)}`)).toEqual([]);
}

test.describe.configure({ mode: 'serial' });

test.beforeEach(({ page }) => page.goto('/'));

test('starts empty and explains what to import', async ({ page }) => {
  await expect(page.getByText('No products yet')).toBeVisible();
  await expect(page.getByText('Purchase Date', { exact: false })).toBeVisible();
  await expectAccessible(page);
});

test('offers a sample that can be imported as it is', async ({ page }, testInfo) => {
  const downloading = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Sample files' }).click();
  // Material opens menus at the end of the body, outside the page's landmarks.
  await expectAccessible(page, ['region']);
  await page.getByRole('menuitem', { name: 'Valid rows' }).click();
  const download = await downloading;

  expect(download.suggestedFilename()).toBe('inventory-valid.xlsx');
  const workbook = testInfo.outputPath(download.suggestedFilename());
  await download.saveAs(workbook);
  await importFile(page, workbook);

  await expect(page.getByText('36 rows imported')).toBeVisible();
  await expect(dialog(page)).toHaveCount(0);
  const summary = page.locator('app-summary-card');
  await expect(summary).toContainText('32');
  await expect(summary).toContainText('36 stock entries');
  await expect(summary).toContainText('$63,952.30');
  await expect(firstRow(page)).toContainText('20 Dec 2026');
});

test('does not present rows from an earlier import as errors', async ({ page }) => {
  await importFile(page, sample('inventory-valid.xlsx'));

  await expect(dialog(page)).toContainText('All 36 rows are already in the inventory');
  await expect(dialog(page).getByRole('table')).toHaveCount(0);
  await expect(page.locator('app-summary-card')).toContainText('36 stock entries');
});

test('lists each rejected row and returns to an unmoved page', async ({ page }) => {
  await expect(firstRow(page)).toBeVisible();
  const position = () => table(page).evaluate((element) => element.getBoundingClientRect().top);
  const before = await position();

  await importFile(page, sample('inventory-with-errors.xlsx'));

  await expect(dialog(page)).toContainText(
    '6 rows imported, 9 rejected, 1 already in the inventory',
  );
  const rejected = dialog(page).getByRole('table', { name: 'Rejected rows' });
  for (const [row, column, problem] of [
    ['5', 'Product SKU + Purchase Date', 'already in row 3'],
    ['7', 'Unit Price', '#DIV/0!'],
    ['9', 'Unit Price', 'refers to itself'],
    ['10', 'Product Name', 'is empty'],
    ['11', 'Purchase Date', "'2026-02-31' is not a valid date"],
    ['14', 'Purchase Date', '2062-03-01 is in the future'],
    ['15', 'Quantity', 'must be a whole number'],
  ]) {
    const line = rejected
      .getByRole('row')
      .filter({ has: page.getByRole('cell', { name: row, exact: true }) });
    await expect(line).toContainText(column);
    await expect(line).toContainText(problem);
  }
  await expectAccessible(page);

  await page.keyboard.press('Escape');
  await expect(dialog(page)).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Import data' })).toBeFocused();
  expect(await position()).toBe(before);
});

test('explains why a file cannot be read', async ({ page }) => {
  await importFile(page, {
    name: 'notes.xlsx',
    mimeType: '',
    buffer: Buffer.from('plain text'),
  });

  await expect(dialog(page)).toContainText('notes.xlsx');
  await expect(dialog(page)).toContainText('not a readable Excel workbook');
});

test('offers a template that has the right columns', async ({ page }) => {
  await importFile(page, sample('inventory-template.xlsx'));

  await expect(dialog(page)).toContainText('headers but no data rows');
});

test('sorts and pages through all products', async ({ page }) => {
  await page.getByRole('button', { name: 'Unit price' }).click();
  await expect(firstRow(page)).toContainText('$3.29');
  await page.getByRole('button', { name: 'Unit price' }).click();
  await expect(firstRow(page)).toContainText('$1,387.25');

  await expect(page.getByText('1 – 10 of 42')).toBeVisible();
  await page.getByRole('button', { name: 'Next page' }).click();
  await expect(page.getByText('11 – 20 of 42')).toBeVisible();

  await page.getByRole('button', { name: 'Stock age (days)' }).click();
  await expect(page.getByText('1 – 10 of 42')).toBeVisible();
  await expect(firstRow(page)).toContainText('20 Dec 2026');
});

test('searches and filters by category', async ({ page }) => {
  await page.getByRole('searchbox').fill('dell');
  await expect(firstRow(page)).toContainText('Dell');
  await expect(page.getByText('1 – 5 of 5')).toBeVisible();

  await page.getByRole('combobox', { name: 'Category' }).click();
  await page.getByRole('option', { name: 'Monitors' }).click();
  await expect(table(page).locator('tbody tr').filter({ hasNotText: 'Monitors' })).toHaveCount(0);
  await expectAccessible(page);

  await page.getByRole('searchbox').fill('no such product');
  await expect(page.getByText('No products match these filters.')).toBeVisible();
  await expectAccessible(page);

  await page.getByRole('button', { name: 'Clear filters' }).click();
  await expect(page.getByText('1 – 10 of 42')).toBeVisible();
  await expect(page.getByRole('searchbox')).toBeFocused();
});

test('imports a dropped file', async ({ page }) => {
  await expect(firstRow(page)).toBeVisible();
  const bytes = readFileSync(sample('inventory-valid.xlsx')).toString('base64');
  const files = await page.evaluateHandle((content) => {
    const transfer = new DataTransfer();
    const data = Uint8Array.from(atob(content), (character) => character.charCodeAt(0));
    transfer.items.add(new File([data], 'stock.xlsx'));
    return transfer;
  }, bytes);

  await page.dispatchEvent('main', 'dragenter', { dataTransfer: files });
  const target = page.getByText('Drop the Excel file to import it');
  await expect(target).toBeVisible();
  await page.dispatchEvent('app-file-drop div', 'drop', { dataTransfer: files });

  await expect(target).toHaveCount(0);
  await expect(dialog(page)).toContainText('All 36 rows are already in the inventory');
});

test('restores pages from history and refreshes a shared link', async ({ page }) => {
  const first = await firstRow(page).innerText();
  const requests: string[] = [];
  page.on('request', (request) => {
    if (new URL(request.url()).pathname === '/api/products') requests.push(request.url());
  });

  await page.getByRole('button', { name: 'Next page' }).click();
  await expect(page).toHaveURL(/\/inventory\?page=2$/);
  await expect(firstRow(page)).not.toHaveText(first, { useInnerText: true });
  const second = await firstRow(page).innerText();
  await page.goBack();
  await expect(firstRow(page)).toHaveText(first, { useInnerText: true });
  await page.goForward();
  await expect(firstRow(page)).toHaveText(second, { useInnerText: true });
  expect(requests).toHaveLength(1);

  await page.reload();
  await expect(firstRow(page)).toHaveText(second, { useInnerText: true });
  expect(requests).toHaveLength(2);
});

test('recovers when the server comes back', async ({ page }) => {
  await page.route('**/api/products?*', (route) => route.fulfill({ status: 502 }));
  await page.reload();
  await expect(page.getByRole('alert')).toContainText('Could not load products');

  await page.unroute('**/api/products?*');
  await page.getByRole('button', { name: 'Retry' }).click();

  await expect(firstRow(page)).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);
});

for (const width of [320, 768, 1280]) {
  test(`does not scroll sideways at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 800 });
    await expect(firstRow(page)).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width);
  });
}
