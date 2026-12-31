import { TestBed } from '@angular/core/testing';
import { InventorySummary } from '../../models/inventory';
import { SummaryCard } from './summary-card';

describe('SummaryCard', () => {
  async function render(summary: InventorySummary | undefined): Promise<string[]> {
    const fixture = TestBed.createComponent(SummaryCard);
    fixture.componentRef.setInput('summary', summary);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    return Array.from(root.querySelectorAll('dd')).map((dd) =>
      dd.textContent!.replace(/\s+/g, ' ').trim(),
    );
  }

  it('formats the figures', async () => {
    const figures = await render({
      productCount: 1200,
      entryCount: 3400,
      inventoryValue: 1234567.8,
      averageStockAgeDays: 141.6,
    });

    expect(figures).toEqual(['1,200', '3,400 stock entries', '$1,234,567.80', '141.6 days']);
  });

  it('uses the singular for one', async () => {
    const figures = await render({
      productCount: 1,
      entryCount: 1,
      inventoryValue: 0,
      averageStockAgeDays: 1,
    });

    expect(figures).toEqual(['1', '1 stock entry', '$0.00', '1 day']);
  });

  it('shows a dash when there is no average age', async () => {
    const figures = await render({
      productCount: 0,
      entryCount: 0,
      inventoryValue: 0,
      averageStockAgeDays: null,
    });

    expect(figures[3]).toBe('–');
  });

  it('shows dashes before the summary has loaded', async () => {
    expect(await render(undefined)).toEqual(['–', '–', '–']);
  });
});
