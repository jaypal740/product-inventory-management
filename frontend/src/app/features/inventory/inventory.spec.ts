import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { ImportResult } from './models/inventory';
import { settle } from '../../testing';
import { setupInventory, pageOf, widget, summary, workbook, params } from './inventory.testing';

describe('Inventory browsing', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('shows import instructions instead of a table for an empty inventory', async () => {
    const { root, load, text } = setupInventory();
    await load(pageOf([]));

    expect(text()).toContain('No products yet. Import an Excel file to get started.');
    expect(root.querySelector('table')).toBeNull();
  });

  it('restores the inventory query from a shared URL', async () => {
    const { root, productsRequest, load } = setupInventory();
    await load();
    await TestBed.inject(Router).navigateByUrl(
      '/?page=2&size=25&sort=sku&direction=asc&search=widget&category=Hardware',
    );
    await settle();
    const request = productsRequest();
    expect(params(request)).toEqual({ page: '1', size: '25', sort: 'sku,asc' });
    expect(request.request.params.get('category')).toBe('Hardware');
    expect(request.request.params.get('search')).toBe('widget');
    request.flush(pageOf([widget], 36, 1));
    await settle();
    expect(root.querySelector<HTMLInputElement>('input[type=search]')?.value).toBe('widget');
  });

  it('asks for the newest purchases first', async () => {
    const { productsRequest, summaryRequest } = setupInventory();
    const request = productsRequest();
    expect(params(request)).toEqual({ page: '0', size: '10', sort: 'purchaseDate,desc' });
    request.flush(pageOf([widget]));
    summaryRequest().flush(summary);
    await settle();
  });

  it('shows a product row with its purchase date unshifted', async () => {
    const { root, load } = setupInventory();
    await load();

    const cells = Array.from(root.querySelectorAll('tbody tr td')).map((td) =>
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
    const { text, load } = setupInventory();
    await load();

    expect(text('app-summary-card')).toContain('$5,000.00');
    expect(text('app-summary-card')).toContain('142 days');
  });

  it('sorts on the server and returns to the first page', async () => {
    const { productsRequest, load, click, header, nextPage } = setupInventory();
    await load();
    await click(nextPage());
    const second = productsRequest();
    expect(params(second).page).toBe('1');
    second.flush(pageOf([widget], 25, 1));
    await settle();

    await click(header('sku'));

    const sorted = productsRequest();
    expect(params(sorted)).toEqual({ page: '0', size: '10', sort: 'sku,asc' });
    sorted.flush(pageOf([widget], 25));
    await settle();
  });

  it('reverses the direction instead of clearing the sort', async () => {
    const { http, productsRequest, load, click, header } = setupInventory();
    await load();

    await click(header('purchaseDate'));
    const ascending = productsRequest();
    expect(params(ascending).sort).toBe('purchaseDate,asc');
    ascending.flush(pageOf([widget]));
    await settle();

    await click(header('purchaseDate'));
    http.expectNone((r) => r.url === '/api/products');
    expect(header('purchaseDate')?.getAttribute('aria-sort')).toBe('descending');
    await settle();
  });

  it('requests the chosen page size', async () => {
    const { root, productsRequest, load, click } = setupInventory();
    await load();

    await click(root.querySelector('mat-paginator .mat-mdc-select-trigger'));
    const option = Array.from(document.querySelectorAll('mat-option')).find(
      (o) => o.textContent?.trim() === '25',
    );
    await click(option!);

    const request = productsRequest();
    expect(params(request)).toEqual({ page: '0', size: '25', sort: 'purchaseDate,desc' });
    request.flush(pageOf([widget], 25));
    await settle();
  });

  it('cancels a superseded request so it cannot overwrite a newer one', async () => {
    const { productsRequest, text, load, click, header } = setupInventory();
    await load();

    await click(header('sku'));
    const older = productsRequest();
    await click(header('name'));
    const newer = productsRequest();

    expect(older.cancelled).toBe(true);
    newer.flush(pageOf([{ ...widget, name: 'Newer' }]));
    await settle();
    expect(text('tbody')).toContain('Newer');
  });

  it('keeps the old rows while loading the next page', async () => {
    const { productsRequest, text, load, click, nextPage } = setupInventory();
    await load();

    await click(nextPage());

    expect(text('tbody')).toContain('WID-1');
    expect(text()).toContain('Loading…');
    productsRequest().flush(pageOf([widget], 25, 1));
    await settle();
    expect(text()).not.toContain('Loading…');
  });

  it('searches from the first page once typing stops', async () => {
    const { http, productsRequest, load, click, nextPage, type, searchRequest } = setupInventory();
    await load();
    await click(nextPage());
    productsRequest().flush(pageOf([widget], 25, 1));
    await settle();

    type('wi');
    type(' widget ');
    http.expectNone((r) => r.url === '/api/products');
    const request = await searchRequest();
    expect(request.request.params.get('search')).toBe('widget');
    expect(params(request).page).toBe('0');
    request.flush(pageOf([widget]));
    await settle();
  });

  it('filters by category and clears the filters', async () => {
    const { root, http, productsRequest, button, text, load, click, type } = setupInventory();
    await load();
    await click(root.querySelector('.category .mat-mdc-select-trigger'));
    const options = Array.from(document.querySelectorAll('mat-option'));
    expect(options.map((o) => o.textContent?.trim())).toEqual([
      'All categories',
      'Cables',
      'Hardware',
    ]);
    await click(options[1]);

    const request = productsRequest();
    expect(request.request.params.get('category')).toBe('Cables');
    request.flush(pageOf([]));
    await settle();
    expect(text()).toContain('No products match these filters.');
    expect(text()).not.toContain('No products yet');

    // A search still waiting to be sent must not come back after clearing.
    type('late');
    TestBed.tick();
    await click(button('Clear filters'));
    http.expectNone((r) => r.url === '/api/products');
    expect(TestBed.inject(Router).url).toBe('/');
    expect(text()).not.toContain('No products match');
    await new Promise((resolve) => setTimeout(resolve, 300));
    await settle();
    expect(text('tbody')).toContain('WID-1');
  });

  it('keeps the search when a request fails, so that it can be changed', async () => {
    const { root, text, load, type, searchRequest } = setupInventory();
    await load();
    type('wid');
    (await searchRequest()).flush('', { status: 502, statusText: 'Bad Gateway' });
    await settle();

    expect(text('[role=alert]')).toContain('Could not load products.');
    expect(root.querySelector('table')).toBeNull();
    expect(root.querySelector<HTMLInputElement>('input[type=search]')?.value).toBe('wid');
  });

  it('keeps the filters after an import that stored nothing', async () => {
    const { root, http, load, choose, type, searchRequest } = setupInventory();
    await load();
    type('wid');
    (await searchRequest()).flush(pageOf([widget]));
    await settle();

    await choose(workbook);
    http.expectOne('/api/imports').flush({
      totalRows: 1,
      imported: 0,
      rejected: 1,
      alreadyImported: [],
      errors: [{ row: 2, column: 'Quantity', message: 'is empty' }],
    } satisfies ImportResult);
    await settle();

    expect(root.querySelector<HTMLInputElement>('input[type=search]')?.value).toBe('wid');
  });

  it('labels the paginator in rows and groups large counts', async () => {
    const { text, load } = setupInventory();
    await load(pageOf([widget], 12345));

    expect(text('mat-paginator')).toContain('Rows per page');
    expect(text('mat-paginator')).toContain('1 – 10 of 12,345');
  });
});
