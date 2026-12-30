import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { Component, Resource, Signal, computed, inject, linkedSignal, signal } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatMenuModule } from '@angular/material/menu';
import { MatPaginator, MatPaginatorIntl, PageEvent } from '@angular/material/paginator';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatSort, MatSortHeader, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { finalize, map, timer } from 'rxjs';
import { ImportReport, ImportReportData, describeOutcome } from './import-report/import-report';
import {
  InventoryApi,
  ProductQuery,
  ProductSortField,
  describeFailure,
  isResponseLost,
} from './inventory-api';
import { paginatorLabels } from './paginator-labels';
import { SummaryCard } from './summary-card/summary-card';

// Set by the build. Only the hosted demo is shared by strangers.
declare const SHARED_DEMO: boolean;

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
    MatButton,
    MatMenuModule,
    MatPaginator,
    MatSort,
    MatSortHeader,
    MatTableModule,
    SummaryCard,
  ],
  providers: [{ provide: MatPaginatorIntl, useFactory: paginatorLabels }],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  private readonly api = inject(InventoryApi);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);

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

  protected readonly sharedDemo = SHARED_DEMO;
  protected readonly loadingSlowly = toSignal(timer(5000).pipe(map(() => true)), {
    initialValue: false,
  });
  protected readonly importing = signal(false);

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

  private openReport(data: ImportReportData): void {
    this.dialog.open<ImportReport, ImportReportData>(ImportReport, {
      data,
      width: '46rem',
      maxWidth: 'calc(100vw - 2rem)',
      autoFocus: 'first-heading',
    });
  }

  private reloadFromFirstPage(): void {
    this.query.update((query) => ({ ...query, page: 0 }));
    this.summaryRevision.update((revision) => revision + 1);
  }

  // The empty state is gone after an import, so the dialog needs a button that stays to return to.
  protected chooseFile(returnFocusTo: MatButton, input: HTMLInputElement): void {
    returnFocusTo.focus();
    input.click();
  }

  protected importFrom(input: HTMLInputElement): void {
    const file = input.files?.[0];
    // Without this, choosing the same file again fires no change event.
    input.value = '';
    if (!file) {
      return;
    }
    this.importing.set(true);
    this.api
      .importFile(file)
      .pipe(finalize(() => this.importing.set(false)))
      .subscribe({
        next: (result) => {
          if (result.imported === result.totalRows) {
            this.snackBar.open(`${file.name}: ${describeOutcome(result)}`, undefined, {
              duration: 6000,
            });
          } else {
            this.openReport({ fileName: file.name, outcome: result });
          }
          this.reloadFromFirstPage();
        },
        error: (error: unknown) => {
          let failure = describeFailure(error);
          if (isResponseLost(error)) {
            failure +=
              ' The file may still have been imported, so check the table before importing it again.';
            this.reloadFromFirstPage();
          }
          this.openReport({ fileName: file.name, outcome: failure });
        },
      });
  }
}
