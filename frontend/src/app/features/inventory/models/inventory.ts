export const PRODUCT_COLUMNS = [
  'sku',
  'name',
  'category',
  'purchaseDate',
  'unitPrice',
  'quantity',
  'stockAgeDays',
] as const;
export type ProductSortField = (typeof PRODUCT_COLUMNS)[number];
export const PAGE_SIZES = [10, 25, 50];

export interface ProductQuery {
  page: number;
  size: number;
  sort: ProductSortField;
  direction: 'asc' | 'desc';
}

/** An empty search or category matches everything. */
export interface ProductFilter {
  search: string;
  category: string;
}

export interface Product {
  id: number;
  sku: string;
  name: string;
  category: string;
  /** Calendar date, yyyy-MM-dd. */
  purchaseDate: string;
  unitPrice: number;
  quantity: number;
  stockAgeDays: number;
}

export interface ProductPage {
  content: Product[];
  page: { size: number; number: number; totalElements: number; totalPages: number };
}

export interface InventorySummary {
  productCount: number;
  entryCount: number;
  inventoryValue: number;
  averageStockAgeDays: number | null;
}

export interface RowError {
  row: number;
  column: string;
  message: string;
}

export interface KnownRow {
  row: number;
  sku: string;
  purchaseDate: string;
}

export interface ImportResult {
  totalRows: number;
  imported: number;
  rejected: number;
  /** Rows stored by an earlier import. They are not counted as rejected. */
  alreadyImported: KnownRow[];
  errors: RowError[];
}
