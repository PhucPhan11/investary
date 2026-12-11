import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { AutomationCenter } from './automation-center';

@Component({ template: '<p class="child">child page</p>' })
class ChildPage {}

describe('AutomationCenter', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'automation',
            component: AutomationCenter,
            children: [
              { path: '', component: ChildPage },
              { path: 'jobs', component: ChildPage },
            ],
          },
        ]),
      ],
    });
  });

  function active(harness: RouterTestingHarness): string[] {
    return [...harness.routeNativeElement!.querySelectorAll('.subnav__link--active')].map((a) => a.textContent?.trim() ?? '');
  }

  it('renders the child page and marks only the current section as active', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/automation');
    expect(harness.routeNativeElement!.querySelector('.child')).not.toBeNull();
    expect(active(harness)).toEqual(['Overview']);

    await harness.navigateByUrl('/automation/jobs');
    expect(active(harness)).toEqual(['Jobs']);
  });
});
