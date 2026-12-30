import { formatNumber } from '@angular/common';
import { MatPaginatorIntl } from '@angular/material/paginator';

export function paginatorLabels(): MatPaginatorIntl {
  const labels = new MatPaginatorIntl();
  const count = (value: number) => formatNumber(value, 'en-US');
  labels.itemsPerPageLabel = 'Rows per page';
  labels.getRangeLabel = (page, size, length) => {
    const first = length ? page * size + 1 : 0;
    const last = Math.min((page + 1) * size, length);
    return `${count(first)} – ${count(last)} of ${count(length)}`;
  };
  return labels;
}
