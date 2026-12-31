import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ImportResult } from './models/inventory';
import { settle } from '../../testing';
import {
  type InventoryTestContext,
  setupInventory,
  successfulImport,
  pageOf,
  widget,
  summary,
  workbook,
  pageParams,
} from './inventory.testing';

describe('Workbook uploads', () => {
  let inventory: InventoryTestContext;
  beforeEach(() => {
    inventory = setupInventory();
  });
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('cancels a pending page when an import changes inventory', async () => {
    const pending = inventory.productsRequest();
    inventory.flushCategories();
    const oldSummary = inventory.summaryRequest();
    await inventory.chooseFile(workbook);
    inventory.uploadRequest().flush(successfulImport());
    await settle();
    expect(pending.cancelled).toBe(true);
    expect(oldSummary.cancelled).toBe(true);
    await inventory.load();
  });

  it('imports a dropped workbook', async () => {
    await inventory.load();
    inventory.drag('dragenter', []);
    expect(inventory.dropTarget()).not.toBeNull();
    expect(inventory.drag('dragover', []).defaultPrevented).toBe(true);

    expect(inventory.drag('drop', [workbook]).defaultPrevented).toBe(true);

    expect(inventory.dropTarget()).toBeNull();
    const upload = inventory.uploadRequest();
    // A second file dropped during the import is ignored.
    inventory.drag('drop', [workbook]);
    upload.flush(successfulImport());
    await settle();
    await inventory.load();
  });

  it('hides the drop target when a drag leaves without uploading', async () => {
    await inventory.load();
    inventory.drag('dragenter', []);
    inventory.dropTarget()!.dispatchEvent(new Event('dragleave'));
    await settle();
    expect(inventory.dropTarget()).toBeNull();
    inventory.expectNoUpload();
  });

  it('closes the samples menu when a workbook is dropped', async () => {
    await inventory.load();
    await inventory.clickButton('Sample files');
    expect(inventory.button('Sample files').getAttribute('aria-expanded')).toBe('true');

    inventory.drag('drop', [workbook]);
    await settle();

    expect(inventory.button('Sample files').getAttribute('aria-expanded')).not.toBe('true');
    inventory.uploadRequest();
  });

  it('refuses several files and other file types', async () => {
    await inventory.load();

    inventory.drag('drop', [workbook, workbook]);
    await settle();
    expect(inventory.notification()).toContain('Drop one file at a time.');

    TestBed.inject(MatSnackBar).dismiss();
    inventory.drag('drop', [new File(['x'], 'photo.png')]);
    await vi.waitFor(() =>
      expect(inventory.notification()).toContain('photo.png is not an .xlsx or .xls file.'),
    );
  });

  it('leaves dragged text alone', async () => {
    await inventory.load();
    expect(inventory.drag('dragover', [], ['text/plain']).defaultPrevented).toBe(false);
    inventory.drag('dragenter', [], ['text/plain']);
    expect(inventory.dropTarget()).toBeNull();
  });

  it('offers the import action in the empty state', async () => {
    await inventory.load(pageOf([]));
    const input = inventory.fileInput();
    const openFilePicker = vi.spyOn(input, 'click').mockImplementation(() => undefined);

    await inventory.click(inventory.root.querySelector('.empty button'));

    expect(openFilePicker).toHaveBeenCalled();
    // The empty state disappears after an import, so the dialog must return focus to the header.
    expect(document.activeElement).toBe(inventory.button('Import data'));
  });

  it('offers sample workbooks to download', async () => {
    await inventory.load();
    await inventory.clickButton('Sample files');

    const links = Array.from(document.querySelectorAll('a[mat-menu-item]'));
    expect(links.map((a) => [a.textContent?.trim(), a.getAttribute('href')])).toEqual([
      ['Valid rows', 'samples/inventory-valid.xlsx'],
      ['Rows with errors', 'samples/inventory-with-errors.xlsx'],
      ['Blank template', 'samples/inventory-template.xlsx'],
    ]);
  });

  it('opens the file picker from the Import data button', async () => {
    await inventory.load();
    const input = inventory.fileInput();
    const openFilePicker = vi.spyOn(input, 'click').mockImplementation(() => undefined);

    inventory.button('Import data').click();

    expect(openFilePicker).toHaveBeenCalled();
    expect(input.accept).toBe('.xlsx,.xls');
  });

  it.each([
    [new File(['text'], 'stock.csv'), 'not an .xlsx or .xls file'],
    [new File([], 'stock.xlsx'), 'is empty'],
    [new File([new Uint8Array(10 * 1024 * 1024 + 1)], 'stock.xls'), '10 MB'],
  ] as const)('rejects invalid selections before uploading (%s)', async (file, reason) => {
    await inventory.load();
    await inventory.chooseFile(file);
    inventory.expectNoUpload();
    expect(document.body.textContent).toContain(reason);
  });

  it('uploads the chosen file and blocks a second import meanwhile', async () => {
    await inventory.load();
    const input = inventory.fileInput();
    const resetFileInput = vi.fn();
    Object.defineProperty(input, 'value', { set: resetFileInput, get: () => '' });

    await inventory.chooseFile(workbook);

    const upload = inventory.uploadRequest();
    expect(upload.request.method).toBe('POST');
    expect((upload.request.body as FormData).get('file')).toBeInstanceOf(File);
    expect(inventory.button('Importing…').getAttribute('aria-disabled')).toBe('true');
    expect(inventory.text('main > [role=status]')).toBe('Importing…');
    const openFilePicker = vi.spyOn(input, 'click').mockImplementation(() => undefined);
    inventory.button('Importing…').click();
    expect(openFilePicker).not.toHaveBeenCalled();
    expect(resetFileInput).toHaveBeenCalledWith('');

    upload.flush(successfulImport());
    await settle();
    expect(inventory.button('Import data').getAttribute('aria-disabled')).not.toBe('true');
    await inventory.load();
  });

  it('shows the import outcome and reloads from the first page', async () => {
    await inventory.load();
    await inventory.nextPage();
    inventory.productsRequest().flush(pageOf([widget], 25, 1));
    await settle();

    await inventory.chooseFile(workbook);
    inventory.uploadRequest().flush({
      totalRows: 45,
      imported: 42,
      rejected: 3,
      alreadyImported: [],
      errors: [{ row: 7, column: 'Quantity', message: 'Quantity must be a whole number' }],
    } satisfies ImportResult);
    await settle();

    const dialog = inventory.importDialog()!;
    expect(dialog.querySelector('h2')?.textContent).toBe('42 rows imported, 3 rejected');
    expect(dialog.textContent).toContain('stock.xlsx');
    expect(dialog.querySelector('tbody')?.textContent).toContain('Quantity must be a whole number');
    const products = inventory.productsRequest();
    expect(pageParams(products).page).toBe('0');
    products.flush(pageOf([widget]));
    inventory.flushCategories();
    inventory.summaryRequest().flush({ ...summary, inventoryValue: 9000 });
    await settle();
    expect(inventory.text('app-summary-card')).toContain('$9,000.00');
  });

  it('confirms a clean import without opening a dialog', async () => {
    await inventory.load();
    await inventory.chooseFile(workbook);
    inventory.uploadRequest().flush(successfulImport(36));
    await settle();
    await inventory.load();

    expect(inventory.notification()).toContain('stock.xlsx: 36 rows imported');
    expect(inventory.importDialog()).toBeNull();
  });

  it('reloads the summary after an import even if an older request is pending', async () => {
    inventory.productsRequest().flush(pageOf([widget]));
    inventory.flushCategories();
    const pendingSummary = inventory.summaryRequest();

    await inventory.chooseFile(workbook);
    inventory.uploadRequest().flush(successfulImport());
    await settle();

    expect(pendingSummary.cancelled).toBe(true);
    await inventory.load();
  });
});
