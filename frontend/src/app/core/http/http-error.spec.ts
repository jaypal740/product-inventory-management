import { HttpErrorResponse } from '@angular/common/http';
import { describeFailure, isResponseLost } from './http-error';

describe('HTTP failures', () => {
  it('keeps internal errors private', () => {
    const error = new Error('internal details');
    expect(describeFailure(error)).toBe('The request failed.');
    expect(isResponseLost(error)).toBe(false);
  });

  it.each([null, '<html>error</html>', { detail: 42 }, { detail: '   ' }])(
    'falls back to the HTTP status for %j',
    (error) => {
      const response = new HttpErrorResponse({ status: 503, error });
      expect(describeFailure(response)).toBe('The request failed with status 503.');
    },
  );
});
