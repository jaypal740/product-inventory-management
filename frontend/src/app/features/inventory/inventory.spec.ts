import { provideRouter, Router } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Inventory } from './inventory';
import { ImportResult, InventorySummary, Product, ProductPage } from './models/inventory';
import { settle } from '../../testing';

const widget: Product = {
  id: 1,
  sku: 'WID-1',
  name: 'Widget',
  category: 'Hardware',
  purchaseDate: '2026-01-31',
  unitPrice: 1234.5,
  quantity: 1200,
  stockAgeDays: 333,
};

const summary: InventorySummary = {
  productCount: 1,
  entryCount: 2,
  inventoryValue: 5000,
  averageStockAgeDays: 142,
};

function pageOf(content: Product[], totalElements = content.length, number = 0): ProductPage {
  return {
    content,
    page: { size: 10, number, totalElements, totalPages: Math.ceil(totalElements / 10) },
  };
}

describe('Dashboard', () => {
  let fixture: ComponentFixture<Inventory>;
  let http: HttpTestingController;
  let root: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '', component: Inventory }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Inventory);
    root = fixture.nativeElement as HTMLElement;
    TestBed.tick();
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  const productsRequest = (): TestRequest => http.expectOne((r) => r.url === '/api/products');
  // The categories are requested whenever the summary is.
  const summaryRequest = (): TestRequest => {
    http
      .match('/api/products/categories')
      .filter((request) => !request.cancelled)
      .forEach((request) => request.flush(['Cables', 'Hardware']));
    return http.expectOne('/api/products/summary');
  };
  const text = (selector = 'main'): string =>
    (root.querySelector(selector)?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const button = (label: string): HTMLButtonElement => {
    const found = Array.from(root.querySelectorAll('button')).find(
      (b) => b.textContent?.trim() === label,
    );
    if (!found) {
      throw new Error(`No button "${label}"`);
    }
    return found;
  };
  const params = (request: TestRequest) => ({
    page: request.request.params.get('page'),
    size: request.request.params.get('size'),
    sort: request.request.params.get('sort'),
  });

  async function load(page = pageOf([widget], 25)): Promise<void> {
    productsRequest().flush(page);
    summaryRequest().flush(summary);
    await settle();
  }

  async function click(element: Element | null): Promise<void> {
    (element as HTMLElement).click();
    await settle();
  }

  const header = (column: string) => root.querySelector(`th.mat-column-${column}`);
  const nextPage = () => root.querySelector('button[aria-label="Next page"]');

  async function choose(file: File): Promise<void> {
    const input = root.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    input.dispatchEvent(new Event('change'));
    await settle();
  }

  const workbook = new File(['x'], 'stock.xlsx');

  it('restores the inventory query from a shared URL', async () => {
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

  it('cancels a pending page when an import changes inventory', async () => {
    const pending = productsRequest();
    const oldSummary = summaryRequest();
    await choose(workbook);
    http
      .expectOne('/api/imports')
      .flush({ totalRows: 1, imported: 1, rejected: 0, alreadyImported: [], errors: [] });
    await settle();
    expect(pending.cancelled).toBe(true);
    expect(oldSummary.cancelled).toBe(true);
    await load();
  });

  it('asks for the newest purchases first', async () => {
    const request = productsRequest();
    expect(params(request)).toEqual({ page: '0', size: '10', sort: 'purchaseDate,desc' });
    request.flush(pageOf([widget]));
    summaryRequest().flush(summary);
    await settle();
  });

  it('shows a product row with its purchase date unshifted', async () => {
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
    await load();

    expect(text('app-summary-card')).toContain('$5,000.00');
    expect(text('app-summary-card')).toContain('142 days');
  });

  it('sorts on the server and returns to the first page', async () => {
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
    await load();

    await click(nextPage());

    expect(text('tbody')).toContain('WID-1');
    expect(text()).toContain('Loading…');
    productsRequest().flush(pageOf([widget], 25, 1));
    await settle();
    expect(text()).not.toContain('Loading…');
  });

  const type = (text: string) => {
    const input = root.querySelector<HTMLInputElement>('input[type=search]')!;
    input.value = text;
    input.dispatchEvent(new Event('input'));
  };
  const searchRequest = () =>
    vi.waitFor(() => {
      TestBed.tick();
      return productsRequest();
    });

  it('searches from the first page once typing stops', async () => {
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
    await load();
    type('wid');
    (await searchRequest()).flush('', { status: 502, statusText: 'Bad Gateway' });
    await settle();

    expect(text('[role=alert]')).toContain('Could not load products.');
    expect(root.querySelector('table')).toBeNull();
    expect(root.querySelector<HTMLInputElement>('input[type=search]')?.value).toBe('wid');
  });

  it('keeps the filters after an import that stored nothing', async () => {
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

  function drag(name: string, files: File[], types = ['Files']): Event {
    const event = new Event(name, { bubbles: true, cancelable: true });
    Object.assign(event, { dataTransfer: { types, files, dropEffect: '' } });
    window.dispatchEvent(event);
    TestBed.tick();
    return event;
  }

  it('imports a dropped workbook', async () => {
    await load();
    drag('dragenter', []);
    expect(root.querySelector('app-file-drop div')).not.toBeNull();
    expect(drag('dragover', []).defaultPrevented).toBe(true);

    expect(drag('drop', [workbook]).defaultPrevented).toBe(true);

    expect(root.querySelector('app-file-drop div')).toBeNull();
    const upload = http.expectOne('/api/imports');
    // A second file dropped during the import is ignored.
    drag('drop', [workbook]);
    upload.flush({ totalRows: 1, imported: 1, rejected: 0, alreadyImported: [], errors: [] });
    await settle();
    await load();
  });

  it('hides the drop target when a drag leaves without uploading', async () => {
    await load();
    drag('dragenter', []);
    root.querySelector('app-file-drop div')!.dispatchEvent(new Event('dragleave'));
    await settle();
    expect(root.querySelector('app-file-drop div')).toBeNull();
    http.expectNone('/api/imports');
  });

  it('keeps the table usable if categories fail to load', async () => {
    productsRequest().flush(pageOf([widget]));
    http
      .expectOne('/api/products/categories')
      .flush(null, { status: 503, statusText: 'Unavailable' });
    http.expectOne('/api/products/summary').flush(summary);
    await settle();
    expect(text('[role=alert]')).toContain('Could not load the categories.');
    expect(text('tbody')).toContain(widget.sku);
  });

  it('closes the samples menu when a workbook is dropped', async () => {
    await load();
    await click(button('Sample files'));
    expect(button('Sample files').getAttribute('aria-expanded')).toBe('true');

    drag('drop', [workbook]);
    await settle();

    expect(button('Sample files').getAttribute('aria-expanded')).not.toBe('true');
    http.expectOne('/api/imports');
  });

  it('refuses several files and other file types', async () => {
    await load();
    const message = () => document.querySelector('mat-snack-bar-container')?.textContent;

    drag('drop', [workbook, workbook]);
    await settle();
    expect(message()).toContain('Drop one file at a time.');

    TestBed.inject(MatSnackBar).dismiss();
    drag('drop', [new File(['x'], 'photo.png')]);
    await vi.waitFor(() => expect(message()).toContain('photo.png is not an .xlsx or .xls file.'));
  });

  it('leaves dragged text alone', async () => {
    await load();
    expect(drag('dragover', [], ['text/plain']).defaultPrevented).toBe(false);
    drag('dragenter', [], ['text/plain']);
    expect(root.querySelector('app-file-drop div')).toBeNull();
  });

  it('says when there are no products', async () => {
    await load(pageOf([]));

    expect(text()).toContain('No products yet. Import an Excel file to get started.');
    expect(root.querySelector('table')).toBeNull();
  });

  it('offers the import action in the empty state', async () => {
    await load(pageOf([]));
    const input = root.querySelector<HTMLInputElement>('input[type=file]')!;
    const open = vi.spyOn(input, 'click').mockImplementation(() => undefined);

    await click(root.querySelector('.empty button'));

    expect(open).toHaveBeenCalled();
    // The empty state disappears after an import, so the dialog must return focus to the header.
    expect(document.activeElement).toBe(button('Import data'));
  });

  it('labels the paginator in rows and groups large counts', async () => {
    await load(pageOf([widget], 12345));

    expect(text('mat-paginator')).toContain('Rows per page');
    expect(text('mat-paginator')).toContain('1 – 10 of 12,345');
  });

  it('offers a retry when loading fails', async () => {
    productsRequest().flush('<html>Bad gateway</html>', { status: 502, statusText: 'Bad Gateway' });
    summaryRequest().flush(summary);
    await settle();
    expect(text('[role=alert]')).toContain(
      'Could not load products. The server is not responding (502).',
    );
    expect(text()).not.toContain('No products yet');

    await click(button('Retry'));
    expect(document.activeElement).toBe(button('Import data'));
    productsRequest().flush(pageOf([widget]));
    await settle();

    expect(root.querySelector('[role=alert]')).toBeNull();
    expect(text('tbody')).toContain('WID-1');
  });

  it('reports a failed summary and still lists products', async () => {
    productsRequest().flush(pageOf([widget]));
    summaryRequest().error(new ProgressEvent('error'));
    await settle();

    expect(text('[role=alert]')).toContain('Could not load the summary. Cannot reach the server.');
    expect(text('tbody')).toContain('WID-1');

    await click(button('Retry'));
    http.expectOne('/api/products/summary').flush(summary);
    await settle();
    expect(root.querySelector('[role=alert]')).toBeNull();
  });

  it('offers sample workbooks to download', async () => {
    await load();
    await click(button('Sample files'));

    const links = Array.from(document.querySelectorAll('a[mat-menu-item]'));
    expect(links.map((a) => [a.textContent?.trim(), a.getAttribute('href')])).toEqual([
      ['Valid rows', 'samples/inventory-valid.xlsx'],
      ['Rows with errors', 'samples/inventory-with-errors.xlsx'],
      ['Blank template', 'samples/inventory-template.xlsx'],
    ]);
  });

  it('opens the file picker from the Import data button', async () => {
    await load();
    const input = root.querySelector<HTMLInputElement>('input[type=file]')!;
    const open = vi.spyOn(input, 'click').mockImplementation(() => undefined);

    button('Import data').click();

    expect(open).toHaveBeenCalled();
    expect(input.accept).toBe('.xlsx,.xls');
  });

  it.each([
    [new File(['text'], 'stock.csv'), 'not an .xlsx or .xls file'],
    [new File([], 'stock.xlsx'), 'is empty'],
    [new File([new Uint8Array(10 * 1024 * 1024 + 1)], 'stock.xls'), '10 MB'],
  ] as const)('rejects invalid selections before uploading (%s)', async (file, reason) => {
    await load();
    await choose(file);
    http.expectNone('/api/imports');
    expect(document.body.textContent).toContain(reason);
  });

  it('uploads the chosen file and blocks a second import meanwhile', async () => {
    await load();
    const input = root.querySelector<HTMLInputElement>('input[type=file]')!;
    const reset = vi.fn();
    Object.defineProperty(input, 'value', { set: reset, get: () => '' });

    await choose(workbook);

    const upload = http.expectOne('/api/imports');
    expect(upload.request.method).toBe('POST');
    expect((upload.request.body as FormData).get('file')).toBeInstanceOf(File);
    expect(button('Importing…').getAttribute('aria-disabled')).toBe('true');
    expect(text('main > [role=status]')).toBe('Importing…');
    const open = vi.spyOn(input, 'click').mockImplementation(() => undefined);
    button('Importing…').click();
    expect(open).not.toHaveBeenCalled();
    expect(reset).toHaveBeenCalledWith('');

    upload.flush({
      totalRows: 1,
      imported: 1,
      rejected: 0,
      alreadyImported: [],
      errors: [],
    } satisfies ImportResult);
    await settle();
    expect(button('Import data').getAttribute('aria-disabled')).not.toBe('true');
    await load();
  });

  it('shows the import outcome and reloads from the first page', async () => {
    await load();
    await click(nextPage());
    productsRequest().flush(pageOf([widget], 25, 1));
    await settle();

    await choose(workbook);
    http.expectOne('/api/imports').flush({
      totalRows: 45,
      imported: 42,
      rejected: 3,
      alreadyImported: [],
      errors: [{ row: 7, column: 'Quantity', message: 'Quantity must be a whole number' }],
    } satisfies ImportResult);
    await settle();

    const dialog = document.querySelector('mat-dialog-container')!;
    expect(dialog.querySelector('h2')?.textContent).toBe('42 rows imported, 3 rejected');
    expect(dialog.textContent).toContain('stock.xlsx');
    expect(dialog.querySelector('tbody')?.textContent).toContain('Quantity must be a whole number');
    const products = productsRequest();
    expect(params(products).page).toBe('0');
    products.flush(pageOf([widget]));
    summaryRequest().flush({ ...summary, inventoryValue: 9000 });
    await settle();
    expect(text('app-summary-card')).toContain('$9,000.00');
  });

  it('confirms a clean import without opening a dialog', async () => {
    await load();
    await choose(workbook);
    http
      .expectOne('/api/imports')
      .flush({ totalRows: 36, imported: 36, rejected: 0, alreadyImported: [], errors: [] });
    await settle();
    await load();

    expect(document.querySelector('mat-snack-bar-container')?.textContent).toContain(
      'stock.xlsx: 36 rows imported',
    );
    expect(document.querySelector('mat-dialog-container')).toBeNull();
  });

  it('reloads the summary after an import even if an older request is pending', async () => {
    productsRequest().flush(pageOf([widget]));
    const stale = summaryRequest();

    await choose(workbook);
    http
      .expectOne('/api/imports')
      .flush({ totalRows: 1, imported: 1, rejected: 0, alreadyImported: [], errors: [] });
    await settle();

    expect(stale.cancelled).toBe(true);
    await load();
  });

  const reportText = () => document.querySelector('mat-dialog-container')?.textContent ?? '';

  const failures = [
    {
      name: 'the problem detail',
      body: { title: 'Bad Request', detail: 'The file has no "SKU" column.' },
      status: 400,
      message: 'The file has no "SKU" column.',
    },
    {
      name: 'a plain message for a proxy 413',
      body: '<html>413 Request Entity Too Large</html>',
      status: 413,
      message: 'The file is too large to upload.',
    },
  ];

  for (const failure of failures) {
    it(`shows ${failure.name} when an import fails`, async () => {
      await load();
      await choose(workbook);

      http
        .expectOne('/api/imports')
        .flush(failure.body, { status: failure.status, statusText: 'Error' });
      await settle();

      expect(reportText()).toContain(failure.message);
      expect(button('Import data').getAttribute('aria-disabled')).not.toBe('true');
    });
  }

  const lostResponses = [
    { name: 'the gateway times out', status: 504, message: 'The server took too long to respond' },
    { name: 'the server is unreachable', status: 0, message: 'Cannot reach the server.' },
  ];

  for (const { name, status, message } of lostResponses) {
    it(`warns that the file may have been saved and reloads when ${name}`, async () => {
      await load(pageOf([]));
      await choose(workbook);

      const upload = http.expectOne('/api/imports');
      if (status) {
        upload.flush('<html></html>', { status, statusText: 'Error' });
      } else {
        upload.error(new ProgressEvent('error'));
      }
      await settle();
      await load();

      expect(reportText()).toContain(message);
      expect(reportText()).toContain('The file may still have been imported');
      expect(text('tbody')).toContain('WID-1');
    });
  }
});

describe('Dashboard while the server starts', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('explains the wait only when it is long', () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(Inventory);
    const root = fixture.nativeElement as HTMLElement;
    TestBed.tick();
    expect(root.textContent).toContain('Loading products…');
    expect(root.textContent).not.toContain('The server may be starting up');

    vi.advanceTimersByTime(5000);
    TestBed.tick();
    expect(root.textContent).toContain('The server may be starting up');
  });
});
