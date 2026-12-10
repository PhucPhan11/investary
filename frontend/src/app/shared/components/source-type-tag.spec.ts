import { TestBed } from '@angular/core/testing';

import { SourceTypeTag, sourceRoute } from './source-type-tag';

describe('SourceTypeTag', () => {
  it('labels a personal note as the user\'s own note', () => {
    const fixture = TestBed.createComponent(SourceTypeTag);
    fixture.componentRef.setInput('type', 'NOTE');
    fixture.detectChanges();
    const tag: HTMLElement = fixture.nativeElement.querySelector('.tag');
    expect(tag.textContent?.trim()).toBe('Your note');
    expect(tag.classList).toContain('tag--note');
  });

  it('keeps PDF and email tags', () => {
    const fixture = TestBed.createComponent(SourceTypeTag);
    fixture.componentRef.setInput('type', 'DOCUMENT');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent.trim()).toBe('PDF');
    fixture.componentRef.setInput('type', 'EMAIL');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent.trim()).toBe('Email');
  });

  it('routes each source type to its page', () => {
    expect(sourceRoute('DOCUMENT', 'd1')).toEqual(['/documents', 'd1']);
    expect(sourceRoute('EMAIL', 'e1')).toEqual(['/emails', 'e1']);
    expect(sourceRoute('NOTE', 'n1')).toEqual(['/notes', 'n1']);
  });
});
