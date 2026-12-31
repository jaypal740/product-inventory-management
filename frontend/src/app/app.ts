import { Component } from '@angular/core';
import { Inventory } from './features/inventory/inventory';

@Component({
  selector: 'app-root',
  imports: [Inventory],
  template: '<app-inventory />',
})
export class App {}
