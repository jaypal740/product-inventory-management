import { Observable, of, tap } from 'rxjs';
import { ProductPage, ProductFilter, ProductQuery } from '../models/inventory';

const MAX_PAGES = 20;
const CACHE_TTL_MS = 30_000;

export class ProductPageCache {
  private pages = new Map<string, { page: ProductPage; expiresAt: number }>();

  read(
    query: ProductQuery,
    filter: ProductFilter,
    load: () => Observable<ProductPage>,
  ): Observable<ProductPage> {
    const currentPages = this.pages;
    const key = JSON.stringify([
      query.page,
      query.size,
      query.sort,
      query.direction,
      filter.search,
      filter.category,
    ]);
    const entry = currentPages.get(key);
    if (entry && entry.expiresAt > Date.now()) return of(entry.page);

    return load().pipe(
      tap((page) => {
        currentPages.delete(key);
        if (currentPages.size >= MAX_PAGES) currentPages.delete(currentPages.keys().next().value!);
        currentPages.set(key, { page, expiresAt: Date.now() + CACHE_TTL_MS });
      }),
    );
  }

  clear(): void {
    // Pending responses can only populate the old map.
    this.pages = new Map();
  }
}
