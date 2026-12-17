import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { HoldButton } from './Craft';
import { Switch } from './Field';

const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

describe('HoldButton', () => {
  it('fires only after the full hold, and a short press does nothing', async () => {
    const onConfirm = vi.fn();
    const user = userEvent.setup();
    render(<HoldButton label="Hold to send" holdingLabel="Keep holding…" onConfirm={onConfirm} />);
    const button = screen.getByRole('button', { name: 'Hold to send' });

    await user.click(button);
    await wait(50);
    expect(onConfirm).not.toHaveBeenCalled();

    await user.pointer({ keys: '[MouseLeft>]', target: button });
    await wait(1100);
    await user.pointer({ keys: '[/MouseLeft]', target: button });
    expect(onConfirm).toHaveBeenCalledTimes(1);
  });

  it('can be held from the keyboard', async () => {
    const onConfirm = vi.fn();
    const user = userEvent.setup();
    render(<HoldButton label="Hold to send" holdingLabel="Keep holding…" onConfirm={onConfirm} />);
    screen.getByRole('button', { name: 'Hold to send' }).focus();
    await user.keyboard('[Space>]');
    await wait(1100);
    await user.keyboard('[/Space]');
    expect(onConfirm).toHaveBeenCalledTimes(1);
  });
});

describe('Switch', () => {
  it('still toggles with its squash thumb', async () => {
    const onChange = vi.fn();
    const user = userEvent.setup();
    render(<Switch checked={false} onChange={onChange} label="Email alerts" />);
    await user.click(screen.getByRole('switch', { name: 'Email alerts' }));
    expect(onChange).toHaveBeenCalledWith(true);
  });
});
