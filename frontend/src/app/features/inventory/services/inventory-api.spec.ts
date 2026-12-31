import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { InventoryApi } from './inventory-api';

describe('Inventory API', () => {
  let api: InventoryApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(InventoryApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('preserves special characters in search and category filters', async () => {
    const filters = { search: 'A+B & 50%', category: 'Audio & Video' };
    const response = firstValueFrom(
      api.products({ page: 1, size: 25, sort: 'unitPrice', direction: 'asc' }, filters),
    );
    const request = http.expectOne((req) => req.url === '/api/products' && req.method === 'GET');
    const url = new URL(request.request.urlWithParams, 'http://localhost');

    expect(Object.fromEntries(url.searchParams)).toEqual({
      ...filters,
      page: '1',
      size: '25',
      sort: 'unitPrice,asc',
    });
    const page = { content: [], page: { size: 25, number: 1, totalElements: 0, totalPages: 0 } };
    request.flush(page);
    await expect(response).resolves.toEqual(page);
  });

  it('sends the original workbook once and leaves the multipart boundary to the browser', async () => {
    const workbook = new File(['data'], 'inventory.xlsx');
    const response = firstValueFrom(api.importFile(workbook));
    const upload = http.expectOne({ method: 'POST', url: '/api/imports' });

    expect(upload.request.headers.has('Content-Type')).toBe(false);
    expect(upload.request.body).toBeInstanceOf(FormData);
    expect(upload.request.body.getAll('file')).toEqual([workbook]);

    upload.flush(null, { status: 504, statusText: 'Gateway Timeout' });
    await expect(response).rejects.toMatchObject({ status: 504 });
    http.expectNone('/api/imports');
  });
});
