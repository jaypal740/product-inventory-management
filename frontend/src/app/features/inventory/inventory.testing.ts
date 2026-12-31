import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Inventory } from './inventory';
import {
  ImportResult,
  InventorySummary,
  Product,
  ProductPage,
  ProductSortField,
} from './models/inventory';
import { settle } from '../../testing';

export const widget: Product = {
  id: 1,
  sku: 'WID-1',
  name: 'Widget',
  category: 'Hardware',
  purchaseDate: '2026-01-31',
  unitPrice: 1234.5,
  quantity: 1200,
  stockAgeDays: 333,
};

export const summary: InventorySummary = {
  productCount: 1,
  entryCount: 2,
  inventoryValue: 5000,
  averageStockAgeDays: 142,
};

export function pageOf(
  content: Product[],
  totalElements = content.length,
  pageIndex = 0,
): ProductPage {
  return {
    content,
    page: { size: 10, number: pageIndex, totalElements, totalPages: Math.ceil(totalElements / 10) },
  };
}

export function successfulImport(rows = 1): ImportResult {
  return { totalRows: rows, imported: rows, rejected: 0, alreadyImported: [], errors: [] };
}

export const workbook = new File(['x'], 'stock.xlsx');

export const pageParams = ({ request }: TestRequest) => ({
  page: request.params.get('page'),
  size: request.params.get('size'),
  sort: request.params.get('sort'),
});

export function setupInventory() {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '', component: Inventory }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(Inventory);
  const root = fixture.nativeElement as HTMLElement;
  TestBed.tick();
  const productsRequest = (): TestRequest =>
    http.expectOne((request) => request.method === 'GET' && request.url === '/api/products');

  const categoriesRequest = () =>
    http.expectOne({ method: 'GET', url: '/api/products/categories' });
  const summaryRequest = () => http.expectOne({ method: 'GET', url: '/api/products/summary' });
  const uploadRequest = () => http.expectOne({ method: 'POST', url: '/api/imports' });
  const expectNoUpload = () => http.expectNone('/api/imports');
  const expectNoProductRequest = () =>
    http.expectNone((request) => request.url === '/api/products');
  const flushCategories = () => categoriesRequest().flush(['Cables', 'Hardware']);
  const fileInput = () => requiredInput('file');
  const searchInput = () => requiredInput('search');
  const dropTarget = () => root.querySelector('app-file-drop div');
  const importDialog = () => document.querySelector('mat-dialog-container');
  const notification = () => document.querySelector('mat-snack-bar-container')?.textContent;

  function requiredInput(type: 'file' | 'search'): HTMLInputElement {
    const input = root.querySelector<HTMLInputElement>('input[type=' + type + ']');
    if (!input) throw new Error('Missing ' + type + ' input');
    return input;
  }

  const text = (selector = 'main'): string =>
    (root.querySelector(selector)?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const button = (label: string): HTMLButtonElement => {
    const match = Array.from(root.querySelectorAll('button')).find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    if (!match) {
      throw new Error(`No button "${label}"`);
    }
    return match;
  };

  async function load(page = pageOf([widget], 25)): Promise<void> {
    productsRequest().flush(page);
    flushCategories();
    summaryRequest().flush(summary);
    await settle();
  }

  async function click(element: Element | null): Promise<void> {
    if (!(element instanceof HTMLElement)) throw new Error('Expected a clickable element');
    element.click();
    await settle();
  }

  const header = (column: ProductSortField) => root.querySelector(`th.mat-column-${column}`);
  const clickButton = (label: string) => click(button(label));
  const sortBy = (column: ProductSortField) => click(header(column));
  const nextPage = () => click(root.querySelector('button[aria-label="Next page"]'));

  async function chooseFile(file: File): Promise<void> {
    const input = fileInput();
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    input.dispatchEvent(new Event('change'));
    await settle();
  }

  const enterSearch = (value: string) => {
    const input = searchInput();
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };

  const searchRequest = () =>
    vi.waitFor(() => {
      TestBed.tick();
      return productsRequest();
    });

  function drag(name: string, files: File[], types = ['Files']): Event {
    const event = new Event(name, { bubbles: true, cancelable: true });
    Object.assign(event, { dataTransfer: { types, files, dropEffect: '' } });
    window.dispatchEvent(event);
    TestBed.tick();
    return event;
  }

  return {
    root,
    categoriesRequest,
    flushCategories,
    uploadRequest,
    expectNoUpload,
    expectNoProductRequest,
    fileInput,
    searchInput,
    dropTarget,
    importDialog,
    notification,
    productsRequest,
    summaryRequest,
    button,
    clickButton,
    sortBy,
    text,
    load,
    click,
    header,
    nextPage,
    chooseFile,
    drag,
    enterSearch,
    searchRequest,
  };
}

export type InventoryTestContext = ReturnType<typeof setupInventory>;
