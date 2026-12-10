import { guestbook as zhGuestbook } from "../zh/guestbook";

type GuestbookKey = keyof typeof zhGuestbook;

export const guestbook: { [K in GuestbookKey]: string } = {
  "guestbook.title": "Guestbook",
  "guestbook.description": "Any signed-in user (including guests) can leave a message; only admins can view them.",

  "guestbook.form.label": "Message",
  "guestbook.form.placeholder": "Write something…",
  "guestbook.form.counter": "{count}/1000",
  "guestbook.form.submit": "Submit message",
  "guestbook.form.submitting": "Submitting…",
  "guestbook.form.success": "Message submitted; admins can see it.",
  "guestbook.form.empty": "The message cannot be empty.",
  "guestbook.form.tooLong": "The message cannot exceed 1000 characters.",

  "guestbook.list.title": "All messages",
  "guestbook.list.empty": "No messages yet.",
  "guestbook.list.author": "Author",
  "guestbook.list.content": "Message",
  "guestbook.list.createdAt": "Time",
  "guestbook.list.aria": "Guestbook messages",
  "guestbook.list.refresh": "Refresh",
  "guestbook.list.adminOnly": "Only admins can view all messages.",
};
