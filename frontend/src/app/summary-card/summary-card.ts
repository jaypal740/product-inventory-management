import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { InventorySummary } from '../inventory-api';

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
    const rounded = Math.round(days);
    return rounded === 1 ? '1 day' : `${rounded} days`;
  });
}
