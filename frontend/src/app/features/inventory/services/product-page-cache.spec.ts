import { of, Subject, throwError } from 'rxjs';
import { ProductPage } from '../models/inventory';
import { ProductPageCache } from './product-page-cache';

describe('ProductPageCache', () => {
  const query = { page: 0, size: 10, sort: 'sku', direction: 'asc' } as const;
  const filter = { search: '', category: '' };
  const page: ProductPage = {
    content: [],
    page: { number: 0, size: 10, totalElements: 0, totalPages: 0 },
  };
  const load = vi.fn(() => of(page));
  let cache: ProductPageCache;
  beforeEach(() => {
    cache = new ProductPageCache();
    load.mockClear();
  });
  afterEach(() => vi.useRealTimers());

  it('reuses recent results and expires them after 30 seconds', () => {
    vi.useFakeTimers();
    cache.read(query, filter, load).subscribe();
    vi.advanceTimersByTime(29999);
    cache.read(query, filter, load).subscribe();
    expect(load).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(1);
    cache.read(query, filter, load).subscribe();
    expect(load).toHaveBeenCalledTimes(2);
  });
  it('evicts the oldest page when the inventory cache is full', () => {
    for (let index = 0; index <= 20; index++)
      cache.read({ ...query, page: index }, filter, load).subscribe();
    cache.read(query, filter, load).subscribe();
    expect(load).toHaveBeenCalledTimes(22);
  });
  it('does not reuse failed requests or responses from before an import', () => {
    const pending = new Subject<ProductPage>();
    cache.read(query, filter, () => pending).subscribe();
    cache.clear();
    pending.next(page);
    pending.complete();
    const error = vi.fn();
    cache.read(query, filter, () => throwError(() => new Error('Offline'))).subscribe({ error });
    expect(error).toHaveBeenCalledOnce();
    cache.read(query, filter, load).subscribe();
    expect(load).toHaveBeenCalledOnce();
  });
});
