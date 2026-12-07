// Deletes the calling user's account: every file they uploaded, then the auth user.
// Deleting the auth user cascades to profile, posts, comments, messages, reactions,
// follows, memberships and interactions (see migrations). Owned communities pass to
// the next moderator/member via a trigger.
//
// Deploy: supabase functions deploy delete-account
import { createClient } from "npm:@supabase/supabase-js@2";

const BUCKETS = ["post-audio", "comment-audio", "message-audio", "avatars", "community-icons"];

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "method not allowed" }, 405);

  const authHeader = req.headers.get("Authorization") ?? "";
  const url = Deno.env.get("SUPABASE_URL")!;
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;

  // Identify the caller from their own JWT; never trust a user id in the body.
  const userClient = createClient(url, anonKey, { global: { headers: { Authorization: authHeader } } });
  const { data: { user }, error: userError } = await userClient.auth.getUser();
  if (userError || !user) return json({ error: "unauthorized" }, 401);

  const admin = createClient(url, serviceKey, { auth: { persistSession: false } });

  try {
    for (const bucket of BUCKETS) {
      await removeFolder(admin, bucket, user.id);
    }
    const { error } = await admin.auth.admin.deleteUser(user.id);
    if (error) throw error;
    return json({ deleted: true });
  } catch (e) {
    console.error("delete-account failed", user.id, e);
    return json({ error: "deletion failed, please try again" }, 500);
  }
});

// Storage has no recursive delete: list the folder page by page and remove what we find.
// deno-lint-ignore no-explicit-any
async function removeFolder(admin: any, bucket: string, prefix: string): Promise<void> {
  const pageSize = 1000;
  while (true) {
    const { data, error } = await admin.storage.from(bucket).list(prefix, { limit: pageSize });
    if (error) throw error;
    if (!data || data.length === 0) return;

    const files: string[] = [];
    for (const entry of data) {
      const path = `${prefix}/${entry.name}`;
      if (entry.id === null) {
        await removeFolder(admin, bucket, path); // sub-folder
      } else {
        files.push(path);
      }
    }
    if (files.length > 0) {
      const { error: rmError } = await admin.storage.from(bucket).remove(files);
      if (rmError) throw rmError;
    }
    if (data.length < pageSize && files.length === data.length) return;
  }
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}
