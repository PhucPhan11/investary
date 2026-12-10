import { Component, computed, input } from '@angular/core';

/**
 * A stock / cash split drawn as one horizontal bar: the certain stock share, the recommended range (striped), then cash.
 * Widths are plain CSS percentages; the values are the brokerage's, shown as printed.
 */
@Component({
  selector: 'app-split-bar',
  template: `
    <div class="split-bar" [class.split-bar--compact]="compact()" role="img" [attr.aria-label]="label()">
      <span class="split-bar__stock" [style.width.%]="stockMin()"></span>
      <span class="split-bar__range" [style.width.%]="rangeWidth()"></span>
      <span class="split-bar__cash" [style.width.%]="cashWidth()"></span>
    </div>
  `,
})
export class SplitBar {
  readonly stockMin = input.required<number>();
  readonly stockMax = input.required<number>();
  readonly compact = input(false);

  protected readonly rangeWidth = computed(() => Math.max(0, this.stockMax() - this.stockMin()));
  protected readonly cashWidth = computed(() => Math.max(0, 100 - this.stockMax()));
  protected readonly label = computed(
    () =>
      $localize`:@@splitBar.label:Stocks ${this.stockMin()}:stockMin:–${this.stockMax()}:stockMax:%, cash ${100 - this.stockMax()}:cashMin:–${100 - this.stockMin()}:cashMax:%`,
  );
}
