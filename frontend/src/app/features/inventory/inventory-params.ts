import { ParamMap, Params } from '@angular/router';
import { PAGE_SIZES, PRODUCT_COLUMNS, ProductFilter, ProductQuery } from './models/inventory';

const MAX_RESULT_OFFSET = 2_147_483_647;

export function readInventoryParams(params: ParamMap): {
  query: ProductQuery;
  filter: ProductFilter;
} {
  const page = Number(params.get('page'));
  const size = PAGE_SIZES.find((value) => value === Number(params.get('size'))) ?? PAGE_SIZES[0];
  const sort = PRODUCT_COLUMNS.find((column) => column === params.get('sort')) ?? 'purchaseDate';
  return {
    query: {
      page:
        Number.isInteger(page) && page > 0 && (page - 1) * size <= MAX_RESULT_OFFSET ? page - 1 : 0,
      size,
      sort,
      direction: params.get('direction') === 'asc' ? 'asc' : 'desc',
    },
    filter: {
      search: (params.get('search') ?? '').trim().slice(0, 255),
      category: (params.get('category') ?? '').slice(0, 100),
    },
  };
}

export function inventoryParams(query: ProductQuery, filter: ProductFilter): Params {
  return {
    page: query.page ? query.page + 1 : null,
    size: query.size === PAGE_SIZES[0] ? null : query.size,
    sort: query.sort === 'purchaseDate' ? null : query.sort,
    direction: query.direction === 'desc' ? null : query.direction,
    search: filter.search || null,
    category: filter.category || null,
  };
}
