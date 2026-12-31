import { CurrencyPipe, DecimalPipe, formatNumber } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { InventorySummary } from '../../models/inventory';

@Component({
  selector: 'app-summary-card',
  imports: [CurrencyPipe, DecimalPipe],
  templateUrl: './summary-card.html',
  styleUrl: './summary-card.scss',
})
export class SummaryCard {
  readonly summary = input<InventorySummary>();

  protected readonly averageAge = computed(() => {
    const days = this.summary()?.averageStockAgeDays;
    if (days === undefined || days === null) {
      return '–';
    }
    return days === 1 ? '1 day' : `${formatNumber(days, 'en-US', '1.0-1')} days`;
  });
}
