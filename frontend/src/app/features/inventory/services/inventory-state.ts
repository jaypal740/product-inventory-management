import {
  Injectable,
  Resource,
  Signal,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { inventoryParams, readInventoryParams } from '../inventory-params';
import { ProductPageCache } from './product-page-cache';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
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
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly pages = new ProductPageCache();
  private readonly params = toSignal(this.route.queryParamMap.pipe(map(readInventoryParams)), {
    requireSync: true,
  });
  readonly query = computed(() => this.params().query);
  readonly filter = computed(() => this.params().filter);

  // reload() is ignored while a request is in flight, which would keep pre-import figures.
  private readonly inventoryRevision = signal(0);

  private readonly pageRevision = signal(0);

  readonly products = rxResource({
    params: () => ({ query: this.query(), filter: this.filter(), revision: this.pageRevision() }),
    stream: ({ params: { query, filter } }) =>
      this.pages
        .read(query, filter, () => this.inventoryApi.products(query, filter))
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

  changeQuery(query: ProductQuery): void {
    this.navigate(query, this.filter());
  }

  changeFilter(filter: ProductFilter): void {
    this.navigate(
      { ...this.query(), page: 0 },
      filter,
      filter.search !== this.filter().search && filter.category === this.filter().category,
    );
  }

  private navigate(query: ProductQuery, filter: ProductFilter, replaceUrl = false): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: inventoryParams(query, filter),
      replaceUrl,
    });
  }

  retry(): void {
    if (this.products.error()) this.products.reload();
    if (this.summary.error()) this.summary.reload();
    if (this.categories.error()) this.categories.reload();
  }

  private reloadFromFirstPage(): void {
    this.pages.clear();
    this.inventoryRevision.update((revision) => revision + 1);
    if (this.query().page || this.filter().search || this.filter().category) {
      this.navigate({ ...this.query(), page: 0 }, { search: '', category: '' }, true);
    } else {
      this.pageRevision.update((revision) => revision + 1);
    }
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
