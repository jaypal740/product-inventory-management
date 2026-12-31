import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA } from '@angular/material/dialog';
import { ImportResult } from '../../models/inventory';
import { ImportReport } from './import-report';

describe('ImportReport', () => {
  async function render(result: Partial<ImportResult>): Promise<HTMLElement> {
    const data = {
      fileName: 'stock.xlsx',
      outcome: {
        totalRows: 100,
        imported: 0,
        rejected: 0,
        alreadyImported: [],
        errors: [],
        ...result,
      } satisfies ImportResult,
    };
    TestBed.configureTestingModule({ providers: [{ provide: MAT_DIALOG_DATA, useValue: data }] });
    const fixture = TestBed.createComponent(ImportReport);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  const text = (element: Element | null) => element?.textContent?.replace(/\s+/g, ' ').trim();
  const outcome = (root: HTMLElement) => text(root.querySelector('h2'));

  const known = (count: number) =>
    Array.from({ length: count }, (_, i) => ({
      row: i + 2,
      sku: `SKU-${i}`,
      purchaseDate: '2026-01-31',
    }));
  const errors = (count: number) =>
    Array.from({ length: count }, (_, i) => ({
      row: i + 2,
      column: 'Quantity',
      message: 'is empty',
    }));

  const outcomes: [string, Partial<ImportResult>][] = [
    ['100 rows imported', { imported: 100 }],
    ['1 row imported, 99 rejected', { imported: 1, rejected: 99 }],
    [
      '60 rows imported, 10 rejected, 30 already in the inventory',
      { imported: 60, rejected: 10, alreadyImported: known(30) },
    ],
    ['0 rows imported, 100 rejected', { rejected: 100 }],
    [
      'Nothing new. All 1,500 rows are already in the inventory.',
      { totalRows: 1500, alreadyImported: known(1500) },
    ],
    [
      'Nothing new. The only row is already in the inventory.',
      { totalRows: 1, alreadyImported: known(1) },
    ],
  ];

  for (const [expected, result] of outcomes) {
    it(`says "${expected}"`, async () => {
      expect(outcome(await render(result))).toBe(expected);
    });
  }

  it('names the file', async () => {
    expect(text((await render({})).querySelector('.file'))).toContain('stock.xlsx');
  });

  it('lists rejected rows openly and says how to recover', async () => {
    const root = await render({ rejected: 2, errors: errors(2) });

    expect(root.querySelectorAll('[aria-label="Rejected rows"] tbody tr').length).toBe(2);
    expect(text(root)).toContain('Correct these rows in the file and import it again.');
  });

  it('keeps rows that are already in the inventory out of the way until opened', async () => {
    const root = await render({ totalRows: 2, alreadyImported: known(2) });

    const details = root.querySelector('details')!;
    expect(details.open).toBe(false);
    expect(text(details.querySelector('tbody'))).toContain('SKU-0');
    expect(root.querySelector('[aria-label="Rejected rows"]')).toBeNull();
  });

  it('names the known rows the same whether they are open or closed', async () => {
    const root = await render({ totalRows: 2, alreadyImported: known(2) });

    expect(text(root.querySelector('summary'))).toBe('Rows already in the inventory');
  });

  it('limits long lists to 200 rows and says so', async () => {
    const root = await render({
      totalRows: 5000,
      rejected: 1201,
      errors: errors(1201),
      alreadyImported: known(300),
    });

    expect(root.querySelectorAll('[aria-label="Rejected rows"] tbody tr').length).toBe(200);
    expect(text(root)).toContain('Showing the first 200 of 1,201 problems.');
    expect(root.querySelectorAll('details tbody tr').length).toBe(200);
    expect(text(root.querySelector('details'))).toContain('Showing the first 200 of 300.');
  });
});
