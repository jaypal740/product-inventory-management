import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { settle } from '../../testing';
import { setupInventory, pageOf, widget, summary, workbook } from './inventory.testing';

describe('Inventory error recovery', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('keeps the table usable if categories fail to load', async () => {
    const { http, productsRequest, text } = setupInventory();
    productsRequest().flush(pageOf([widget]));
    http
      .expectOne('/api/products/categories')
      .flush(null, { status: 503, statusText: 'Unavailable' });
    http.expectOne('/api/products/summary').flush(summary);
    await settle();
    expect(text('[role=alert]')).toContain('Could not load the categories.');
    expect(text('tbody')).toContain(widget.sku);
  });

  it('offers a retry when loading fails', async () => {
    const { root, productsRequest, summaryRequest, button, text, click } = setupInventory();
    productsRequest().flush('<html>Bad gateway</html>', { status: 502, statusText: 'Bad Gateway' });
    summaryRequest().flush(summary);
    await settle();
    expect(text('[role=alert]')).toContain(
      'Could not load products. The server is not responding (502).',
    );
    expect(text()).not.toContain('No products yet');

    await click(button('Retry'));
    expect(document.activeElement).toBe(button('Import data'));
    productsRequest().flush(pageOf([widget]));
    await settle();

    expect(root.querySelector('[role=alert]')).toBeNull();
    expect(text('tbody')).toContain('WID-1');
  });

  it('reports a failed summary and still lists products', async () => {
    const { root, http, productsRequest, summaryRequest, button, text, click } = setupInventory();
    productsRequest().flush(pageOf([widget]));
    summaryRequest().error(new ProgressEvent('error'));
    await settle();

    expect(text('[role=alert]')).toContain('Could not load the summary. Cannot reach the server.');
    expect(text('tbody')).toContain('WID-1');

    await click(button('Retry'));
    http.expectOne('/api/products/summary').flush(summary);
    await settle();
    expect(root.querySelector('[role=alert]')).toBeNull();
  });

  const reportText = () => document.querySelector('mat-dialog-container')?.textContent ?? '';

  const failures = [
    {
      name: 'the problem detail',
      body: { title: 'Bad Request', detail: 'The file has no "SKU" column.' },
      status: 400,
      message: 'The file has no "SKU" column.',
    },
    {
      name: 'a plain message for a proxy 413',
      body: '<html>413 Request Entity Too Large</html>',
      status: 413,
      message: 'The file is too large to upload.',
    },
  ];

  for (const failure of failures) {
    it(`shows ${failure.name} when an import fails`, async () => {
      const { http, button, load, choose } = setupInventory();
      await load();
      await choose(workbook);

      http
        .expectOne('/api/imports')
        .flush(failure.body, { status: failure.status, statusText: 'Error' });
      await settle();

      expect(reportText()).toContain(failure.message);
      expect(button('Import data').getAttribute('aria-disabled')).not.toBe('true');
    });
  }

  const lostResponses = [
    {
      name: 'the gateway loses the response',
      status: 502,
      message: 'The server is not responding',
    },
    { name: 'the gateway times out', status: 504, message: 'The server took too long to respond' },
    { name: 'the server is unreachable', status: 0, message: 'Cannot reach the server.' },
  ];

  for (const { name, status, message } of lostResponses) {
    it(`warns that the file may have been saved and reloads when ${name}`, async () => {
      const { http, text, load, choose } = setupInventory();
      await load(pageOf([]));
      await choose(workbook);

      const upload = http.expectOne('/api/imports');
      if (status) {
        upload.flush('<html></html>', { status, statusText: 'Error' });
      } else {
        upload.error(new ProgressEvent('error'));
      }
      await settle();
      await load();

      expect(reportText()).toContain(message);
      expect(reportText()).toContain('The file may still have been imported');
      expect(text('tbody')).toContain('WID-1');
    });
  }
});
