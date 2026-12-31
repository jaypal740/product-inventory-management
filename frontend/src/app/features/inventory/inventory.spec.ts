import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { ImportResult } from './models/inventory';
import { settle } from '../../testing';
import {
  type InventoryTestContext,
  setupInventory,
  pageOf,
  widget,
  summary,
  workbook,
  pageParams,
} from './inventory.testing';

describe('Inventory browsing', () => {
  let inventory: InventoryTestContext;
  beforeEach(() => {
    inventory = setupInventory();
  });
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('shows import instructions instead of a table for an empty inventory', async () => {
    await inventory.load(pageOf([]));

    expect(inventory.text()).toContain('No products yet. Import an Excel file to get started.');
    expect(inventory.root.querySelector('table')).toBeNull();
  });

  it('restores the inventory query from a shared URL', async () => {
    await inventory.load();
    await TestBed.inject(Router).navigateByUrl(
      '/?page=2&size=25&sort=sku&direction=asc&search=widget&category=Hardware',
    );
    await settle();
    const request = inventory.productsRequest();
    expect(pageParams(request)).toEqual({ page: '1', size: '25', sort: 'sku,asc' });
    expect(request.request.params.get('category')).toBe('Hardware');
    expect(request.request.params.get('search')).toBe('widget');
    request.flush(pageOf([widget], 36, 1));
    await settle();
    expect(inventory.searchInput().value).toBe('widget');
  });

  it('asks for the newest purchases first', async () => {
    const request = inventory.productsRequest();
    expect(pageParams(request)).toEqual({ page: '0', size: '10', sort: 'purchaseDate,desc' });
    request.flush(pageOf([widget]));
    inventory.flushCategories();
    inventory.summaryRequest().flush(summary);
    await settle();
  });

  it('shows a product row with its purchase date unshifted', async () => {
    await inventory.load();

    const cells = Array.from(inventory.root.querySelectorAll('tbody tr td')).map((td) =>
      td.textContent?.trim(),
    );
    expect(cells).toEqual([
      'WID-1',
      'Widget',
      'Hardware',
      '31 Jan 2026',
      '$1,234.50',
      '1,200',
      '333',
    ]);
  });

  it('shows the summary figures', async () => {
    await inventory.load();

    expect(inventory.text('app-summary-card')).toContain('$5,000.00');
    expect(inventory.text('app-summary-card')).toContain('142 days');
  });

  it('sorts on the server and returns to the first page', async () => {
    await inventory.load();
    await inventory.nextPage();
    const second = inventory.productsRequest();
    expect(pageParams(second).page).toBe('1');
    second.flush(pageOf([widget], 25, 1));
    await settle();

    await inventory.sortBy('sku');

    const sorted = inventory.productsRequest();
    expect(pageParams(sorted)).toEqual({ page: '0', size: '10', sort: 'sku,asc' });
    sorted.flush(pageOf([widget], 25));
    await settle();
  });

  it('reverses the direction instead of clearing the sort', async () => {
    await inventory.load();

    await inventory.sortBy('purchaseDate');
    const ascending = inventory.productsRequest();
    expect(pageParams(ascending).sort).toBe('purchaseDate,asc');
    ascending.flush(pageOf([widget]));
    await settle();

    await inventory.sortBy('purchaseDate');
    inventory.expectNoProductRequest();
    expect(inventory.header('purchaseDate')?.getAttribute('aria-sort')).toBe('descending');
    await settle();
  });

  it('requests the chosen page size', async () => {
    await inventory.load();

    await inventory.click(inventory.root.querySelector('mat-paginator .mat-mdc-select-trigger'));
    const option = Array.from(document.querySelectorAll('mat-option')).find(
      (o) => o.textContent?.trim() === '25',
    );
    await inventory.click(option!);

    const request = inventory.productsRequest();
    expect(pageParams(request)).toEqual({ page: '0', size: '25', sort: 'purchaseDate,desc' });
    request.flush(pageOf([widget], 25));
    await settle();
  });

  it('cancels a superseded request so it cannot overwrite a newer one', async () => {
    await inventory.load();

    await inventory.sortBy('sku');
    const older = inventory.productsRequest();
    await inventory.sortBy('name');
    const newer = inventory.productsRequest();

    expect(older.cancelled).toBe(true);
    newer.flush(pageOf([{ ...widget, name: 'Newer' }]));
    await settle();
    expect(inventory.text('tbody')).toContain('Newer');
  });

  it('keeps the old rows while loading the next page', async () => {
    await inventory.load();

    await inventory.nextPage();

    expect(inventory.text('tbody')).toContain('WID-1');
    expect(inventory.text()).toContain('Loading…');
    inventory.productsRequest().flush(pageOf([widget], 25, 1));
    await settle();
    expect(inventory.text()).not.toContain('Loading…');
  });

  it('searches from the first page once typing stops', async () => {
    await inventory.load();
    await inventory.nextPage();
    inventory.productsRequest().flush(pageOf([widget], 25, 1));
    await settle();

    inventory.enterSearch('wi');
    inventory.enterSearch(' widget ');
    inventory.expectNoProductRequest();
    const request = await inventory.searchRequest();
    expect(request.request.params.get('search')).toBe('widget');
    expect(pageParams(request).page).toBe('0');
    request.flush(pageOf([widget]));
    await settle();
  });

  it('filters by category and clears the filters', async () => {
    await inventory.load();
    await inventory.click(inventory.root.querySelector('.category .mat-mdc-select-trigger'));
    const options = Array.from(document.querySelectorAll('mat-option'));
    expect(options.map((o) => o.textContent?.trim())).toEqual([
      'All categories',
      'Cables',
      'Hardware',
    ]);
    await inventory.click(options[1]);

    const request = inventory.productsRequest();
    expect(request.request.params.get('category')).toBe('Cables');
    request.flush(pageOf([]));
    await settle();
    expect(inventory.text()).toContain('No products match these filters.');
    expect(inventory.text()).not.toContain('No products yet');

    // A search still waiting to be sent must not come back after clearing.
    inventory.enterSearch('late');
    TestBed.tick();
    await inventory.clickButton('Clear filters');
    inventory.expectNoProductRequest();
    expect(TestBed.inject(Router).url).toBe('/');
    expect(inventory.text()).not.toContain('No products match');
    await new Promise((resolve) => setTimeout(resolve, 300));
    await settle();
    expect(inventory.text('tbody')).toContain('WID-1');
  });

  it('keeps the search when a request fails, so that it can be changed', async () => {
    await inventory.load();
    inventory.enterSearch('wid');
    (await inventory.searchRequest()).flush('', { status: 502, statusText: 'Bad Gateway' });
    await settle();

    expect(inventory.text('[role=alert]')).toContain('Could not load products.');
    expect(inventory.root.querySelector('table')).toBeNull();
    expect(inventory.searchInput().value).toBe('wid');
  });

  it('keeps the filters after an import that stored nothing', async () => {
    await inventory.load();
    inventory.enterSearch('wid');
    (await inventory.searchRequest()).flush(pageOf([widget]));
    await settle();

    await inventory.chooseFile(workbook);
    inventory.uploadRequest().flush({
      totalRows: 1,
      imported: 0,
      rejected: 1,
      alreadyImported: [],
      errors: [{ row: 2, column: 'Quantity', message: 'is empty' }],
    } satisfies ImportResult);
    await settle();

    expect(inventory.searchInput().value).toBe('wid');
  });

  it('labels the paginator in rows and groups large counts', async () => {
    await inventory.load(pageOf([widget], 12345));

    expect(inventory.text('mat-paginator')).toContain('Rows per page');
    expect(inventory.text('mat-paginator')).toContain('1 – 10 of 12,345');
  });
});
