import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import LinkAction from "./LinkAction";

describe("LinkAction", () => {
  it("retains semantic button and keyboard behavior with shared styling", async () => {
    const action = vi.fn();
    render(<LinkAction onClick={action}>Save</LinkAction>);
    const button = screen.getByRole("button", { name: "Save" });
    expect(button.tagName).toBe("BUTTON");
    expect(button).toHaveClass("link-action", "link-action--routine");
    button.focus();
    await userEvent.keyboard("{Enter}");
    expect(action).toHaveBeenCalledOnce();
  });
});
