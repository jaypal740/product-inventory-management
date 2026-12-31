import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Inventory } from './inventory';

describe('Dashboard while the server starts', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('explains the wait only when it is long', () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(Inventory);
    const root = fixture.nativeElement as HTMLElement;
    TestBed.tick();
    expect(root.textContent).toContain('Loading products…');
    expect(root.textContent).not.toContain('The server may be starting up');

    vi.advanceTimersByTime(5000);
    TestBed.tick();
    expect(root.textContent).toContain('The server may be starting up');
  });
});
