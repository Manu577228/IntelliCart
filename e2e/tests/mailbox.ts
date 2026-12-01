import { expect, type APIRequestContext } from '@playwright/test';

const mailbox = process.env.INTELLICART_E2E_MAIL_URL ?? 'http://127.0.0.1:8025';

export async function accountMail(context: APIRequestContext, email: string, kind: 'verify-email' | 'recover-password') {
  const recipient = new URLSearchParams({ query: 'to:' + email });
  const pattern = new RegExp('https?://[^\\s"<>]+/' + kind + '#token=([A-Za-z0-9_-]{43})');
  let link: { url: string; token: string } | undefined;

  await expect.poll(async () => {
    const response = await context.get(mailbox + '/api/v1/search?' + recipient);
    if (!response.ok()) return false;
    const result: { messages?: Array<{ ID: string }> } = await response.json();
    for (const { ID: id } of result.messages ?? []) {
      const message = await context.get(mailbox + '/api/v1/message/' + encodeURIComponent(id));
      if (!message.ok()) continue;
      const fields: { Text?: string; HTML?: string } = await message.json();
      const match = pattern.exec((fields.Text ?? '') + ' ' + (fields.HTML ?? ''));
      if (match) {
        link = { url: match[0], token: match[1] };
        return true;
      }
    }
    return false;
  }, { timeout: 12000, message: 'The synthetic account email is available in local Mailpit' }).toBe(true);
  return link!;
}
