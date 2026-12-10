import { Component, input } from '@angular/core';

import { KnowledgeSourceType } from '../../core/models/knowledge.model';

/** Route of a cited or listed source. */
export function sourceRoute(type: KnowledgeSourceType, id: string): unknown[] {
  switch (type) {
    case 'DOCUMENT':
      return ['/documents', id];
    case 'EMAIL':
      return ['/emails', id];
    case 'NOTE':
      return ['/notes', id];
  }
}

/**
 * Tag naming the kind of a source. A personal note is labelled as the user's own note so it is never read as a
 * brokerage statement.
 */
@Component({
  selector: 'app-source-type-tag',
  template: `
    @switch (type()) {
      @case ('DOCUMENT') { <span class="tag tag--plain">PDF</span> }
      @case ('EMAIL') { <span class="tag tag--plain" i18n="@@common.email">Email</span> }
      @case ('NOTE') { <span class="tag tag--note" i18n="@@sourceType.note">Your note</span> }
    }
  `,
})
export class SourceTypeTag {
  readonly type = input.required<KnowledgeSourceType>();
}
