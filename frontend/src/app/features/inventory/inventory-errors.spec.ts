import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { settle } from '../../testing';
import {
  type InventoryTestContext,
  setupInventory,
  pageOf,
  widget,
  summary,
  workbook,
} from './inventory.testing';

describe('Inventory error recovery', () => {
  let inventory: InventoryTestContext;
  beforeEach(() => {
    inventory = setupInventory();
  });
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('keeps the table usable if categories fail to load', async () => {
    inventory.productsRequest().flush(pageOf([widget]));
    inventory.categoriesRequest().flush(null, { status: 503, statusText: 'Unavailable' });
    inventory.summaryRequest().flush(summary);
    await settle();
    expect(inventory.text('[role=alert]')).toContain('Could not load the categories.');
    expect(inventory.text('tbody')).toContain(widget.sku);
  });

  it('offers a retry when loading fails', async () => {
    inventory
      .productsRequest()
      .flush('<html>Bad gateway</html>', { status: 502, statusText: 'Bad Gateway' });
    inventory.flushCategories();
    inventory.summaryRequest().flush(summary);
    await settle();
    expect(inventory.text('[role=alert]')).toContain(
      'Could not load products. The server is not responding (502).',
    );
    expect(inventory.text()).not.toContain('No products yet');

    await inventory.clickButton('Retry');
    expect(document.activeElement).toBe(inventory.button('Import data'));
    inventory.productsRequest().flush(pageOf([widget]));
    await settle();

    expect(inventory.root.querySelector('[role=alert]')).toBeNull();
    expect(inventory.text('tbody')).toContain('WID-1');
  });

  it('reports a failed summary and still lists products', async () => {
    inventory.productsRequest().flush(pageOf([widget]));
    inventory.flushCategories();
    inventory.summaryRequest().error(new ProgressEvent('error'));
    await settle();

    expect(inventory.text('[role=alert]')).toContain(
      'Could not load the summary. Cannot reach the server.',
    );
    expect(inventory.text('tbody')).toContain('WID-1');

    await inventory.clickButton('Retry');
    inventory.summaryRequest().flush(summary);
    await settle();
    expect(inventory.root.querySelector('[role=alert]')).toBeNull();
  });

  const reportText = () => inventory.importDialog()?.textContent ?? '';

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
      await inventory.load();
      await inventory.chooseFile(workbook);

      inventory
        .uploadRequest()
        .flush(failure.body, { status: failure.status, statusText: 'Error' });
      await settle();

      expect(reportText()).toContain(failure.message);
      expect(inventory.button('Import data').getAttribute('aria-disabled')).not.toBe('true');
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
      await inventory.load(pageOf([]));
      await inventory.chooseFile(workbook);

      const upload = inventory.uploadRequest();
      if (status) {
        upload.flush('<html></html>', { status, statusText: 'Error' });
      } else {
        upload.error(new ProgressEvent('error'));
      }
      await settle();
      await inventory.load();

      expect(reportText()).toContain(message);
      expect(reportText()).toContain('The file may still have been imported');
      expect(inventory.text('tbody')).toContain('WID-1');
    });
  }
});
