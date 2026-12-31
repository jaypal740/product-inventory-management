import {
  Injectable,
  Resource,
  Signal,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { defer, finalize, map, tap } from 'rxjs';
import { describeFailure, isResponseLost } from '../../../core/http/http-error';
import { ProductFilter, ProductQuery } from '../models/inventory';
import { InventoryApi } from './inventory-api';

// A resource has no value while it loads new params; keep showing the previous one.
function lastValue<T>(resource: Resource<T | undefined>): Signal<T | undefined> {
  return linkedSignal<T | undefined, T | undefined>({
    source: () => (resource.hasValue() ? resource.value() : undefined),
    computation: (next, previous) => next ?? previous?.value,
  });
}

@Injectable()
export class InventoryState {
  private readonly inventoryApi = inject(InventoryApi);
  readonly query = signal<ProductQuery>({
    page: 0,
    size: 10,
    sort: 'purchaseDate',
    direction: 'desc',
  });
  readonly filter = signal<ProductFilter>({ search: '', category: '' });

  // reload() is ignored while a request is in flight, which would keep pre-import figures.
  private readonly inventoryRevision = signal(0);

  readonly products = rxResource({
    params: () => ({ query: this.query(), filter: this.filter() }),
    stream: ({ params: { query, filter } }) =>
      this.inventoryApi
        .products(query, filter)
        .pipe(map((page) => ({ ...page, filtered: !!(filter.search || filter.category) }))),
  });
  readonly categories = rxResource({
    params: () => this.inventoryRevision(),
    stream: () => this.inventoryApi.categories(),
  });
  readonly summary = rxResource({
    params: () => this.inventoryRevision(),
    stream: () => this.inventoryApi.summary(),
  });

  readonly displayedPage = lastValue(this.products);
  readonly displayedSummary = lastValue(this.summary);
  readonly displayedCategories = lastValue(this.categories);

  readonly loadFailure = computed(() => {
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

  readonly importing = signal(false);

  changeFilter(filter: ProductFilter): void {
    this.filter.set(filter);
    this.query.update((query) => ({ ...query, page: 0 }));
  }

  retry(): void {
    this.query.update((query) => ({ ...query }));
    this.inventoryRevision.update((revision) => revision + 1);
  }

  /** Without filters, because they could hide the rows that were just imported. */
  private reloadFromFirstPage(): void {
    this.changeFilter({ search: '', category: '' });
    this.inventoryRevision.update((revision) => revision + 1);
  }

  importFile(file: File) {
    return defer(() => {
      this.importing.set(true);
      return this.inventoryApi.importFile(file);
    }).pipe(
      tap({
        next: (result) => {
          if (result.imported > 0) this.reloadFromFirstPage();
        },
        error: (error: unknown) => {
          if (isResponseLost(error)) this.reloadFromFirstPage();
        },
      }),
      finalize(() => this.importing.set(false)),
    );
  }
}
