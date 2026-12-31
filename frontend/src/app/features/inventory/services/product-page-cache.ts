import { Observable, of, tap } from 'rxjs';
import { ProductPage, ProductFilter, ProductQuery } from '../models/inventory';

const MAX_PAGES = 20;
const FRESH_FOR_MS = 30_000;

export class ProductPageCache {
  private pages = new Map<string, { page: ProductPage; expires: number }>();

  read(
    query: ProductQuery,
    filter: ProductFilter,
    load: () => Observable<ProductPage>,
  ): Observable<ProductPage> {
    const pages = this.pages;
    const key = JSON.stringify([
      query.page,
      query.size,
      query.sort,
      query.direction,
      filter.search,
      filter.category,
    ]);
    const entry = pages.get(key);
    if (entry && entry.expires > Date.now()) return of(entry.page);

    return load().pipe(
      tap((page) => {
        pages.delete(key);
        if (pages.size >= MAX_PAGES) pages.delete(pages.keys().next().value!);
        pages.set(key, { page, expires: Date.now() + FRESH_FOR_MS });
      }),
    );
  }

  clear(): void {
    // Pending responses can only populate the old map.
    this.pages = new Map();
  }
}
