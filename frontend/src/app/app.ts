import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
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
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormField } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatMenuModule, MatMenuTrigger } from '@angular/material/menu';
import { MatPaginator, MatPaginatorIntl, PageEvent } from '@angular/material/paginator';
import { MatOption, MatSelect } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatSort, MatSortHeader, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { Subject, debounceTime, finalize, map, timer } from 'rxjs';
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

function carriesFiles(event: DragEvent): boolean {
  return event.dataTransfer?.types.includes('Files') ?? false;
}

@Component({
  selector: 'app-root',
  imports: [
    CurrencyPipe,
    DatePipe,
    DecimalPipe,
    MatButton,
    MatFormField,
    MatInput,
    MatMenuModule,
    MatOption,
    MatPaginator,
    MatSelect,
    MatSort,
    MatSortHeader,
    MatTableModule,
    SummaryCard,
  ],
  providers: [{ provide: MatPaginatorIntl, useFactory: paginatorLabels }],
  templateUrl: './app.html',
  styleUrl: './app.scss',
  host: {
    '(window:dragenter)': 'startDrag($event)',
    '(window:dragover)': 'allowDrop($event)',
    '(window:drop)': 'drop($event)',
  },
})
export class App {
  private readonly api = inject(InventoryApi);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);
  private readonly samplesMenu = viewChild.required(MatMenuTrigger);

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
    search: '',
    category: '',
  });
  protected readonly searchText = signal('');
  private readonly typed = new Subject<string>();

  // reload() is ignored while a request is in flight, which would keep pre-import figures.
  private readonly stockRevision = signal(0);

  protected readonly products = rxResource({
    params: () => this.query(),
    stream: ({ params }) =>
      this.api
        .products(params)
        .pipe(map((page) => ({ ...page, filtered: !!(params.search || params.category) }))),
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
  protected readonly dragging = signal(false);

  constructor() {
    this.typed.pipe(debounceTime(250), takeUntilDestroyed()).subscribe((text) => {
      const search = text.trim();
      if (search !== this.query().search) {
        this.query.update((query) => ({ ...query, page: 0, search }));
      }
    });
  }

  protected search(text: string): void {
    this.searchText.set(text);
    this.typed.next(text);
  }

  protected filterByCategory(category: string): void {
    this.query.update((query) => ({ ...query, page: 0, category }));
  }

  protected clearFilters(): void {
    // Also replaces a search that is still waiting for the typing to stop.
    this.search('');
    this.query.update((query) => ({ ...query, page: 0, search: '', category: '' }));
  }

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
    this.clearFilters();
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

  private canImport(): boolean {
    return !this.importing() && this.dialog.openDialogs.length === 0;
  }

  protected startDrag(event: DragEvent): void {
    if (carriesFiles(event) && this.canImport()) {
      this.dragging.set(true);
    }
  }

  // Without preventDefault here and in drop(), the browser would leave the page to open the file.
  protected allowDrop(event: DragEvent): void {
    if (carriesFiles(event)) {
      event.preventDefault();
      event.dataTransfer!.dropEffect = this.canImport() ? 'copy' : 'none';
    }
  }

  protected drop(event: DragEvent): void {
    if (!carriesFiles(event)) {
      return;
    }
    event.preventDefault();
    this.dragging.set(false);
    if (!this.canImport()) {
      return;
    }
    const files = event.dataTransfer!.files;
    if (files.length !== 1) {
      this.snackBar.open('Drop one file at a time.', undefined, { duration: 6000 });
    } else if (!/\.xlsx?$/i.test(files[0].name)) {
      this.snackBar.open(`${files[0].name} is not an .xlsx or .xls file.`, undefined, {
        duration: 6000,
      });
    } else {
      this.importFile(files[0]);
    }
  }

  private importFile(file: File): void {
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
