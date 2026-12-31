import { HttpErrorResponse } from '@angular/common/http';

/** The server may have finished the request even though no answer of its own arrived. */
export function isResponseLost(error: unknown): boolean {
  return error instanceof HttpErrorResponse && [0, 502, 504].includes(error.status);
}

export function describeFailure(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return 'The request failed.';
  }
  if (error.status === 0) {
    return 'Cannot reach the server. Check your connection and try again.';
  }
  const problem = error.error as { detail?: unknown } | null;
  if (typeof problem?.detail === 'string' && problem.detail.trim()) {
    return problem.detail;
  }
  switch (error.status) {
    case 413:
      return 'The file is too large to upload.';
    case 502:
      return 'The server is not responding (502). Try again in a moment.';
    case 504:
      return 'The server took too long to respond (504).';
    default:
      return `The request failed with status ${error.status}.`;
  }
}
