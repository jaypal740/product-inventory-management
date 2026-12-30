import { TestBed } from '@angular/core/testing';

// whenStable() would wait for requests the test has not answered yet.
export async function settle(): Promise<void> {
  TestBed.tick();
  await new Promise((resolve) => setTimeout(resolve));
  TestBed.tick();
}
