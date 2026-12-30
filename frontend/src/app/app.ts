import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { Component, Resource, Signal, computed, inject, linkedSignal, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSort, MatSortHeader, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { finalize } from 'rxjs';
import { ImportResultPanel } from './import-result/import-result';
import {
  ImportResult,
  InventoryApi,
  ProductQuery,
  ProductSortField,
  describeFailure,
} from './inventory-api';
import { SummaryCard } from './summary-card/summary-card';

// A resource has no value while it loads new params; keep showing the previous one.
function lastValue<T>(resource: Resource<T | undefined>): Signal<T | undefined> {
  return linkedSignal<T | undefined, T | undefined>({
    source: () => (resource.hasValue() ? resource.value() : undefined),
    computation: (next, previous) => next ?? previous?.value,
  });
}

@Component({
  selector: 'app-root',
  imports: [
    CurrencyPipe,
    DatePipe,
    DecimalPipe,
    ImportResultPanel,
    MatButton,
    MatPaginator,
    MatSort,
    MatSortHeader,
    MatTableModule,
    SummaryCard,
  ],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  private readonly api = inject(InventoryApi);

  protected readonly columns: ProductSortField[] = [
    'sku',
    'name',
    'category',
    'purchaseDate',
    'unitPrice',
    'quantity',
    'stockAgeDays',
  ];

  protected readonly query = signal<ProductQuery>({
    page: 0,
    size: 10,
    sort: 'purchaseDate',
    direction: 'desc',
  });
  // reload() is ignored while a request is in flight, which would keep pre-import figures.
  private readonly summaryRevision = signal(0);

  protected readonly products = rxResource({
    params: () => this.query(),
    stream: ({ params }) => this.api.products(params),
  });
  protected readonly summary = rxResource({
    params: () => this.summaryRevision(),
    stream: () => this.api.summary(),
  });

  protected readonly shownPage = lastValue(this.products);
  protected readonly shownSummary = lastValue(this.summary);

  protected readonly loadFailure = computed(() => {
    const productsError = this.products.error();
    if (productsError) {
      return `Could not load products. ${describeFailure(productsError)}`;
    }
    const summaryError = this.summary.error();
    return summaryError ? `Could not load the summary. ${describeFailure(summaryError)}` : null;
  });

  protected readonly importing = signal(false);
  protected readonly importResult = signal<ImportResult | null>(null);
  protected readonly importFailure = signal<string | null>(null);

  protected changeSort({ active, direction }: Sort): void {
    this.query.update((query) => ({
      ...query,
      page: 0,
      sort: active as ProductSortField,
      direction: direction || 'asc',
    }));
  }

  protected changePage({ pageIndex, pageSize }: PageEvent): void {
    this.query.update((query) => ({ ...query, page: pageIndex, size: pageSize }));
  }

  protected retry(): void {
    this.query.update((query) => ({ ...query }));
    this.summaryRevision.update((revision) => revision + 1);
  }

  protected importFrom(input: HTMLInputElement): void {
    const file = input.files?.[0];
    // Without this, choosing the same file again fires no change event.
    input.value = '';
    if (!file) {
      return;
    }
    this.importing.set(true);
    this.importResult.set(null);
    this.importFailure.set(null);
    this.api
      .importFile(file)
      .pipe(finalize(() => this.importing.set(false)))
      .subscribe({
        next: (result) => {
          this.importResult.set(result);
          this.query.update((query) => ({ ...query, page: 0 }));
          this.summaryRevision.update((revision) => revision + 1);
        },
        error: (error: unknown) =>
          this.importFailure.set(`Import failed. ${describeFailure(error)}`),
      });
  }
}
