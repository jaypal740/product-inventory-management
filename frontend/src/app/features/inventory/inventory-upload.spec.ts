import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ImportResult } from './models/inventory';
import { settle } from '../../testing';
import { setupInventory, pageOf, widget, summary, workbook, params } from './inventory.testing';

describe('Workbook uploads', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('cancels a pending page when an import changes inventory', async () => {
    const { http, productsRequest, summaryRequest, load, choose } = setupInventory();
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

  it('imports a dropped workbook', async () => {
    const { root, http, load, drag } = setupInventory();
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
    const { root, http, load, drag } = setupInventory();
    await load();
    drag('dragenter', []);
    root.querySelector('app-file-drop div')!.dispatchEvent(new Event('dragleave'));
    await settle();
    expect(root.querySelector('app-file-drop div')).toBeNull();
    http.expectNone('/api/imports');
  });

  it('closes the samples menu when a workbook is dropped', async () => {
    const { http, button, load, click, drag } = setupInventory();
    await load();
    await click(button('Sample files'));
    expect(button('Sample files').getAttribute('aria-expanded')).toBe('true');

    drag('drop', [workbook]);
    await settle();

    expect(button('Sample files').getAttribute('aria-expanded')).not.toBe('true');
    http.expectOne('/api/imports');
  });

  it('refuses several files and other file types', async () => {
    const { load, drag } = setupInventory();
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
    const { root, load, drag } = setupInventory();
    await load();
    expect(drag('dragover', [], ['text/plain']).defaultPrevented).toBe(false);
    drag('dragenter', [], ['text/plain']);
    expect(root.querySelector('app-file-drop div')).toBeNull();
  });

  it('offers the import action in the empty state', async () => {
    const { root, button, load, click } = setupInventory();
    await load(pageOf([]));
    const input = root.querySelector<HTMLInputElement>('input[type=file]')!;
    const open = vi.spyOn(input, 'click').mockImplementation(() => undefined);

    await click(root.querySelector('.empty button'));

    expect(open).toHaveBeenCalled();
    // The empty state disappears after an import, so the dialog must return focus to the header.
    expect(document.activeElement).toBe(button('Import data'));
  });

  it('offers sample workbooks to download', async () => {
    const { button, load, click } = setupInventory();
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
    const { root, button, load } = setupInventory();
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
    const { http, load, choose } = setupInventory();
    await load();
    await choose(file);
    http.expectNone('/api/imports');
    expect(document.body.textContent).toContain(reason);
  });

  it('uploads the chosen file and blocks a second import meanwhile', async () => {
    const { root, http, button, text, load, choose } = setupInventory();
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
    const { http, productsRequest, summaryRequest, text, load, click, nextPage, choose } =
      setupInventory();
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
    const { http, load, choose } = setupInventory();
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
    const { http, productsRequest, summaryRequest, load, choose } = setupInventory();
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
});
