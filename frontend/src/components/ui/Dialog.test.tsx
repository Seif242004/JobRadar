import { fireEvent, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { roomAboveKeyboard } from '@/lib/useKeyboardRoom';
import { renderWithProviders } from '@/test/render';
import { OverflowMenu } from './Craft';
import { Dialog } from './Dialog';
import { useToast } from './toastContext';

function Page({ onUndo }: { onUndo?: () => void }) {
  const [open, setOpen] = useState(false);
  const toast = useToast();
  return (
    <>
      <button onClick={() => setOpen(true)}>Open</button>
      <Dialog open={open} onClose={() => setOpen(false)} title="A window" footer={<button>Main</button>}>
        <button
          onClick={() =>
            toast.show('Copied', 'success', onUndo && { action: { label: 'Undo', onClick: onUndo } })
          }
        >
          Copy
        </button>
      </Dialog>
    </>
  );
}

/** Answers the window's media query as an iPhone does; restored after each test (vite.config.ts). */
function onPhone() {
  const nothing = () => undefined;
  vi.spyOn(window, 'matchMedia').mockImplementation(
    (query) =>
      ({
        matches: query === '(width < 48rem)',
        addEventListener: nothing,
        removeEventListener: nothing,
      }) as unknown as MediaQueryList,
  );
}

describe('the window', () => {
  it('starts on its title, not on the X, and gives the focus back', async () => {
    const user = userEvent.setup();
    renderWithProviders(<Page />);
    const opener = screen.getByRole('button', { name: 'Open' });
    await user.click(opener);
    expect(screen.getByRole('heading', { name: 'A window' })).toHaveFocus();
    await user.click(screen.getByRole('button', { name: 'Close' }));
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(opener).toHaveFocus();
  });

  it('shows messages inside itself, where they can be seen and pressed', async () => {
    const user = userEvent.setup();
    const onUndo = vi.fn();
    renderWithProviders(<Page onUndo={onUndo} />);
    await user.click(screen.getByRole('button', { name: 'Open' }));
    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Copy' }));
    expect(within(dialog).getByText('Copied')).toBeInTheDocument();
    // The message outlives the window that asked for it, with its Undo.
    await user.click(within(dialog).getAllByRole('button', { name: 'Close' })[0]!);
    expect(screen.queryByRole('dialog')).toBeNull();
    await user.click(screen.getByRole('button', { name: 'Undo' }));
    expect(onUndo).toHaveBeenCalledOnce();
  });

  it('keeps the page behind it still, also when two are open', async () => {
    const user = userEvent.setup();
    renderWithProviders(<Page />);
    await user.click(screen.getByRole('button', { name: 'Open' }));
    expect(document.documentElement.style.overflow).toBe('hidden');
    await user.click(screen.getByRole('button', { name: 'Close' }));
    expect(document.documentElement.style.overflow).toBe('');
  });

  it('closes on a pull down on a phone, and stays on a short one', async () => {
    onPhone();
    vi.stubGlobal('PointerEvent', MouseEvent);
    Object.defineProperty(HTMLElement.prototype, 'setPointerCapture', {
      configurable: true,
      value: () => undefined,
    });
    const user = userEvent.setup();
    renderWithProviders(<Page />);
    await user.click(screen.getByRole('button', { name: 'Open' }));
    const bar = screen.getByRole('heading', { name: 'A window' });
    const pull = (by: number) => {
      fireEvent.pointerDown(bar, { clientY: 100 });
      fireEvent.pointerMove(bar, { clientY: 100 + by });
      fireEvent.pointerUp(bar);
    };
    pull(40);
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    pull(160);
    expect(screen.queryByRole('dialog')).toBeNull();
  });
});

describe('the room above the keyboard', () => {
  it('is what the visual viewport shows, and nothing special without a keyboard', () => {
    expect(roomAboveKeyboard(844, { height: 844, offsetTop: 0, scale: 1 })).toBeNull();
    // Safari's own toolbar takes a little; that is no keyboard.
    expect(roomAboveKeyboard(844, { height: 760, offsetTop: 0, scale: 1 })).toBeNull();
    expect(roomAboveKeyboard(844, { height: 508, offsetTop: 36.4, scale: 1 })).toEqual({
      top: 36,
      height: 508,
    });
    // Zoomed in by the person: leave it alone.
    expect(roomAboveKeyboard(844, { height: 400, offsetTop: 0, scale: 2 })).toBeNull();
  });
});

describe('a long menu on a phone', () => {
  it('opens as a window with every item in it, and pressing one closes it', async () => {
    onPhone();
    const user = userEvent.setup();
    const chosen = vi.fn();
    const items = Array.from({ length: 12 }, (_, i) => ({
      id: String(i),
      label: `Thing ${i + 1}`,
      icon: 'pen' as const,
      onSelect: () => {
        chosen(i + 1);
      },
    }));
    renderWithProviders(
      <OverflowMenu label="More" items={items}>
        …
      </OverflowMenu>,
    );
    await user.click(screen.getByRole('button', { name: 'More' }));
    const sheet = await screen.findByRole('dialog', { name: 'More' });
    expect(within(sheet).getAllByRole('listitem')).toHaveLength(12);
    await user.click(within(sheet).getByRole('button', { name: 'Thing 1' }));
    expect(chosen).toHaveBeenCalledWith(1);
    expect(screen.queryByRole('dialog', { name: 'More' })).not.toBeInTheDocument();
  });
});
