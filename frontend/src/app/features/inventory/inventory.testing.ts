import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Inventory } from './inventory';
import { InventorySummary, Product, ProductPage } from './models/inventory';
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
  number = 0,
): ProductPage {
  return {
    content,
    page: { size: 10, number, totalElements, totalPages: Math.ceil(totalElements / 10) },
  };
}

export const workbook = new File(['x'], 'stock.xlsx');
export const params = (request: TestRequest) => ({
  page: request.request.params.get('page'),
  size: request.request.params.get('size'),
  sort: request.request.params.get('sort'),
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

  const summaryRequest = (): TestRequest => {
    http.expectOne('/api/products/categories').flush(['Cables', 'Hardware']);
    return http.expectOne('/api/products/summary');
  };
  const text = (selector = 'main'): string =>
    (root.querySelector(selector)?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const button = (label: string): HTMLButtonElement => {
    const found = Array.from(root.querySelectorAll('button')).find(
      (b) => b.textContent?.trim() === label,
    );
    if (!found) {
      throw new Error(`No button "${label}"`);
    }
    return found;
  };
  async function load(page = pageOf([widget], 25)): Promise<void> {
    productsRequest().flush(page);
    summaryRequest().flush(summary);
    await settle();
  }

  async function click(element: Element | null): Promise<void> {
    if (!(element instanceof HTMLElement)) throw new Error('Expected a clickable element');
    element.click();
    await settle();
  }

  const header = (column: string) => root.querySelector(`th.mat-column-${column}`);
  const nextPage = () => root.querySelector('button[aria-label="Next page"]');

  async function choose(file: File): Promise<void> {
    const input = root.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    input.dispatchEvent(new Event('change'));
    await settle();
  }
  const type = (text: string) => {
    const input = root.querySelector<HTMLInputElement>('input[type=search]')!;
    input.value = text;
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
    http,
    productsRequest,
    summaryRequest,
    button,
    text,
    load,
    click,
    header,
    nextPage,
    choose,
    drag,
    type,
    searchRequest,
  };
}
