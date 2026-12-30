import {
  Component,
  Resource,
  Signal,
  computed,
  inject,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatMenuModule, MatMenuTrigger } from '@angular/material/menu';
import { MatSnackBar } from '@angular/material/snack-bar';
import { finalize, map, timer } from 'rxjs';
import { FileDrop } from './file-drop/file-drop';
import { ImportReport, ImportReportData, describeOutcome } from './import-report/import-report';
import {
  InventoryApi,
  ProductFilter,
  ProductQuery,
  describeFailure,
  isResponseLost,
} from './inventory-api';
import { ProductFilters } from './product-filters/product-filters';
import { ProductTable } from './product-table/product-table';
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
  imports: [MatButton, MatMenuModule, FileDrop, ProductFilters, ProductTable, SummaryCard],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  private readonly api = inject(InventoryApi);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);
  private readonly samplesMenu = viewChild.required(MatMenuTrigger);

  protected readonly query = signal<ProductQuery>({
    page: 0,
    size: 10,
    sort: 'purchaseDate',
    direction: 'desc',
  });
  protected readonly filter = signal<ProductFilter>({ search: '', category: '' });

  // reload() is ignored while a request is in flight, which would keep pre-import figures.
  private readonly stockRevision = signal(0);

  protected readonly products = rxResource({
    params: () => ({ query: this.query(), filter: this.filter() }),
    stream: ({ params: { query, filter } }) =>
      this.api
        .products(query, filter)
        .pipe(map((page) => ({ ...page, filtered: !!(filter.search || filter.category) }))),
  });
  protected readonly categories = rxResource({
    params: () => this.stockRevision(),
    stream: () => this.api.categories(),
  });
  protected readonly summary = rxResource({
    params: () => this.stockRevision(),
    stream: () => this.api.summary(),
  });

  protected readonly shownPage = lastValue(this.products);
  protected readonly shownSummary = lastValue(this.summary);
  protected readonly shownCategories = lastValue(this.categories);

  protected readonly loadFailure = computed(() => {
    const productsError = this.products.error();
    if (productsError) {
      return `Could not load products. ${describeFailure(productsError)}`;
    }
    const summaryError = this.summary.error();
    if (summaryError) {
      return `Could not load the summary. ${describeFailure(summaryError)}`;
    }
    const categoriesError = this.categories.error();
    return categoriesError
      ? `Could not load the categories. ${describeFailure(categoriesError)}`
      : null;
  });

  protected readonly sharedDemo = SHARED_DEMO;
  protected readonly loadingSlowly = toSignal(timer(5000).pipe(map(() => true)), {
    initialValue: false,
  });
  protected readonly importing = signal(false);

  protected changeFilter(filter: ProductFilter): void {
    this.filter.set(filter);
    this.query.update((query) => ({ ...query, page: 0 }));
  }

  protected retry(): void {
    this.query.update((query) => ({ ...query }));
    this.stockRevision.update((revision) => revision + 1);
  }

  private openReport(data: ImportReportData): void {
    this.dialog.open<ImportReport, ImportReportData>(ImportReport, {
      data,
      width: '46rem',
      maxWidth: 'calc(100vw - 2rem)',
      autoFocus: 'first-heading',
    });
  }

  /** Without filters, because they could hide the rows that were just imported. */
  private reloadFromFirstPage(): void {
    this.changeFilter({ search: '', category: '' });
    this.stockRevision.update((revision) => revision + 1);
  }

  // The dialog returns focus to this button. The one in the empty state is gone by then, and Safari
  // does not focus a button that is clicked.
  protected chooseFile(returnFocusTo: MatButton, input: HTMLInputElement): void {
    returnFocusTo.focus();
    input.click();
  }

  protected importFrom(input: HTMLInputElement): void {
    const file = input.files?.[0];
    // Without this, choosing the same file again fires no change event.
    input.value = '';
    if (file) {
      this.importFile(file);
    }
  }

  protected importFile(file: File): void {
    // A file can be dropped while the menu is open, which would then cover the report.
    this.samplesMenu().closeMenu();
    this.snackBar.dismiss();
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
          if (result.imported > 0) {
            this.reloadFromFirstPage();
          }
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
