import { convertToParamMap } from '@angular/router';
import { readInventoryParams, inventoryParams } from './inventory-params';

describe('inventory URLs', () => {
  it('ignores unsupported sorting, page sizes and invalid pages', () => {
    const { query, filter } = readInventoryParams(
      convertToParamMap({
        page: '-12',
        size: '1000',
        sort: 'invalid',
        direction: 'bad',
        search: 'x'.repeat(300),
        category: 'y'.repeat(180),
      }),
    );
    expect(query).toEqual({ page: 0, size: 10, sort: 'purchaseDate', direction: 'desc' });
    expect(filter.search).toHaveLength(255);
    expect(filter.category).toHaveLength(100);
  });
  it('converts between URL and API page numbers', () => {
    const query = { page: 4, size: 50, sort: 'unitPrice', direction: 'asc' } as const;
    const filter = { search: 'wire & cable', category: 'Tools' };
    const params = inventoryParams(query, filter);
    expect(params['page']).toBe(5);
    expect(readInventoryParams(convertToParamMap(params))).toEqual({ query, filter });
  });
});
