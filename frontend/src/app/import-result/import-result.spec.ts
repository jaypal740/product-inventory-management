import { TestBed } from '@angular/core/testing';
import { ImportResult } from '../inventory-api';
import { ImportResultPanel } from './import-result';

describe('ImportResultPanel', () => {
  async function render(result: ImportResult): Promise<HTMLElement> {
    const fixture = TestBed.createComponent(ImportResultPanel);
    fixture.componentRef.setInput('result', result);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  const rejected = (count: number): ImportResult => ({
    totalRows: count,
    imported: 0,
    rejected: count,
    errors: Array.from({ length: count }, (_, i) => ({
      row: i + 2,
      column: 'SKU',
      message: 'SKU is required',
    })),
  });

  it('uses the singular for one imported row', async () => {
    const root = await render({ totalRows: 2, imported: 1, rejected: 1, errors: [] });

    expect(root.querySelector('[role=status]')?.textContent?.trim()).toBe(
      '1 row imported, 1 rejected',
    );
  });

  it('omits the error table when nothing was rejected', async () => {
    const root = await render({ totalRows: 2, imported: 2, rejected: 0, errors: [] });

    expect(root.querySelector('table')).toBeNull();
  });

  it('renders every problem up to 200', async () => {
    const root = await render(rejected(200));

    expect(root.querySelectorAll('tbody tr').length).toBe(200);
    expect(root.textContent).not.toContain('Showing the first');
  });

  it('renders only the first 200 problems and says so', async () => {
    const root = await render(rejected(201));

    expect(root.querySelectorAll('tbody tr').length).toBe(200);
    expect(root.textContent).toContain('Showing the first 200 of 201 problems');
  });
});
