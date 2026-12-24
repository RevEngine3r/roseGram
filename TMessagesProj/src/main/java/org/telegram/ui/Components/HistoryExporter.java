package org.telegram.ui.Components;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

import tw.nekomimi.nekogram.utils.AlertUtil;

public class HistoryExporter {

    private static final int PAGE_SIZE = 100;
    private static final int MAX_MESSAGES = 100000;
    private static final long MEDIA_WAIT_MS = 60_000;

    public static void export(int account, long dialogId, String title, boolean includeMedia, Activity activity) {
        if (activity == null || dialogId == 0) {
            return;
        }
        File outDir = new File(activity.getExternalFilesDir("export"), sanitize(title) + "-" + System.currentTimeMillis());
        //noinspection ResultOfMethodCallIgnored
        outDir.mkdirs();
        new Fetcher(account, dialogId, includeMedia, title, outDir, activity).start();
    }

    private static class Fetcher {
        final int account;
        final long dialogId;
        final boolean includeMedia;
        final String title;
        final File outDir;
        final Activity activity;
        final ArrayList<TLRPC.Message> collected = new ArrayList<>();
        long minId = 0;

        Fetcher(int account, long dialogId, boolean includeMedia, String title, File outDir, Activity activity) {
            this.account = account;
            this.dialogId = dialogId;
            this.includeMedia = includeMedia;
            this.title = title;
            this.outDir = outDir;
            this.activity = activity;
        }

        void start() {
            fetchPage(0);
        }

        private void fetchPage(long offsetId) {
            TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
            req.peer = MessagesController.getInstance(account).getInputPeer(dialogId);
            if (req.peer == null) {
                fail();
                return;
            }
            req.offset_id = (int) offsetId;
            req.min_id = 0;
            req.max_id = 0;
            req.offset_date = 0;
            req.limit = PAGE_SIZE;
            ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                if (err != null || !(res instanceof TLRPC.TL_messages_messages) || collected.size() >= MAX_MESSAGES) {
                    if (collected.isEmpty()) {
                        fail();
                        return;
                    }
                    finish();
                    return;
                }
                TLRPC.TL_messages_messages r = (TLRPC.TL_messages_messages) res;
                MessagesController mc = MessagesController.getInstance(account);
                mc.putUsers(r.users, true);
                mc.putChats(r.chats, true);
                long pageMin = Long.MAX_VALUE;
                int pageSize = 0;
                for (int i = 0; i < r.messages.size(); i++) {
                    TLRPC.Message m = r.messages.get(i);
                    if (m instanceof TLRPC.TL_messageEmpty) {
                        continue;
                    }
                    collected.add(m);
                    pageSize++;
                    if (m.id < pageMin) {
                        pageMin = m.id;
                    }
                }
                if (pageSize == 0) {
                    finish();
                } else {
                    if (minId == 0 || pageMin < minId) {
                        minId = pageMin;
                    }
                    fetchPage(minId);
                }
            }));
        }

        private void finish() {
            Collections.reverse(collected);
            Thread thread = new Thread(() -> {
                try {
                    writeHtml();
                } catch (Exception e) {
                    FileLog.e(e);
                    AndroidUtilities.runOnUIThread(this::fail);
                }
            }, "HistoryExporter");
            thread.setDaemon(true);
            thread.start();
        }

        private void fail() {
            AndroidUtilities.runOnUIThread(() -> AlertUtil.showToast(LocaleController.getString(R.string.ExportChatHistoryFailed)));
        }

        private void writeHtml() throws Exception {
            MessagesController mc = MessagesController.getInstance(account);
            File mediaDir = new File(outDir, "media");
            //noinspection ResultOfMethodCallIgnored
            mediaDir.mkdirs();
            StringBuilder sb = new StringBuilder(collected.size() * 256);
            sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
            sb.append("<title>").append(escape(title)).append("</title>");
            sb.append("<style>body{font-family:system-ui,sans-serif;background:#f2f2f7;margin:0;padding:16px}");
            sb.append(".m{background:#fff;border-radius:12px;padding:10px 14px;margin:8px 0;max-width:720px}");
            sb.append(".a{font-weight:600;color:#0088cc;font-size:14px}.d{color:#999;font-size:11px;float:right}");
            sb.append(".t{white-space:pre-wrap;word-wrap:break-word;margin-top:4px}");
            sb.append(".s{color:#999;font-style:italic;margin-top:4px}");
            sb.append("img,video{max-width:100%;border-radius:8px;margin-top:6px}");
            sb.append(".f{font-size:12px}.media{margin-top:6px}</style></head><body>");
            sb.append("<h2>").append(escape(title)).append("</h2>");
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
            int exportedMedia = 0;
            for (int i = 0; i < collected.size(); i++) {
                TLRPC.Message m = collected.get(i);
                sb.append("<div class=\"m\">");
                sb.append("<span class=\"d\">").append(sdf.format(new Date(m.date * 1000L))).append("</span>");
                sb.append("<div class=\"a\">").append(escape(resolveAuthor(mc, m))).append("</div>");
                if (m instanceof TLRPC.TL_messageService) {
                    sb.append("<div class=\"s\">").append(escape(serviceLabel(mc, m))).append("</div>");
                } else {
                    if (m.message != null && !m.message.isEmpty()) {
                        sb.append("<div class=\"t\">").append(escape(m.message)).append("</div>");
                    }
                    if (includeMedia) {
                        String mediaHtml = renderMedia(account, m, mediaDir);
                        if (mediaHtml != null) {
                            sb.append("<div class=\"media\">").append(mediaHtml).append("</div>");
                            exportedMedia++;
                        }
                    } else if (m.media != null && !(m.media instanceof TLRPC.TL_messageMediaEmpty)) {
                        sb.append("<div class=\"f\">&#128206; ").append(escape(mediaLabel(m))).append("</div>");
                    }
                }
                sb.append("</div>");
            }
            sb.append("</body></html>");
            File index = new File(outDir, "index.html");
            try (FileOutputStream fos = new FileOutputStream(index)) {
                fos.write(sb.toString().getBytes("utf-8"));
            }
            int count = collected.size();
            int media = exportedMedia;
            AndroidUtilities.runOnUIThread(() -> showDone(activity, index, count, media));
        }
    }

    private static void showDone(Activity activity, File index, int messages, int media) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(LocaleController.getString(R.string.ExportChatHistory));
        builder.setMessage(index.getAbsolutePath() + "\n" + messages + " messages, " + media + " media files");
        builder.setPositiveButton(LocaleController.getString(R.string.Open), (dialog, which) -> {
            try {
                Uri uri;
                if (Build.VERSION.SDK_INT >= 24) {
                    uri = FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", index);
                } else {
                    uri = Uri.fromFile(index);
                }
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, "text/html");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                activity.startActivity(intent);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.show();
    }

    private static String resolveAuthor(MessagesController mc, TLRPC.Message m) {
        long fromId = m.from_id != null ? (m.from_id.user_id != 0 ? m.from_id.user_id : -m.from_id.chat_id) : 0;
        if (fromId > 0) {
            TLRPC.User u = mc.getUser(fromId);
            if (u != null) {
                return UserObject.getUserName(u);
            }
            return "user " + fromId;
        } else if (fromId < 0) {
            TLRPC.Chat c = mc.getChat(-fromId);
            if (c != null) {
                return c.title;
            }
        }
        if (m.post_author != null && !m.post_author.isEmpty()) {
            return m.post_author;
        }
        TLRPC.Chat c = mc.getChat(-peerChannelOrChat(m));
        return c != null ? c.title : "";
    }

    private static long peerChannelOrChat(TLRPC.Message m) {
        if (m.peer_id instanceof TLRPC.TL_peerChannel) {
            return m.peer_id.channel_id;
        } else if (m.peer_id instanceof TLRPC.TL_peerChat) {
            return m.peer_id.chat_id;
        }
        return 0;
    }

    private static String serviceLabel(MessagesController mc, TLRPC.Message m) {
        if (m.action == null) {
            return "service message";
        }
        if (m.action instanceof TLRPC.TL_messageActionChatAddUser) {
            ArrayList<Long> ids = ((TLRPC.TL_messageActionChatAddUser) m.action).users;
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < ids.size(); i++) {
                TLRPC.User u = mc.getUser(ids.get(i));
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(u != null ? UserObject.getUserName(u) : "user " + ids.get(i));
            }
            return names + " joined the group";
        } else if (m.action instanceof TLRPC.TL_messageActionChatDeleteUser) {
            return "user left";
        }
        return m.action.getClass().getSimpleName();
    }

    private static String mediaLabel(TLRPC.Message m) {
        if (m.media == null) {
            return "";
        }
        if (m.media.photo != null) {
            return "photo";
        }
        if (m.media.document != null) {
            for (int i = 0; i < m.media.document.attributes.size(); i++) {
                TLRPC.DocumentAttribute attr = m.media.document.attributes.get(i);
                if (attr instanceof TLRPC.TL_documentAttributeVideo) {
                    return "video";
                } else if (attr instanceof TLRPC.TL_documentAttributeAudio) {
                    return "audio";
                } else if (attr instanceof TLRPC.TL_documentAttributeSticker) {
                    return "sticker";
                }
            }
            String name = m.media.document.file_name;
            return name != null && !name.isEmpty() ? name : "file";
        }
        if (m.media instanceof TLRPC.TL_messageMediaPoll) {
            return "poll";
        }
        if (m.media instanceof TLRPC.TL_messageMediaGeo || m.media instanceof TLRPC.TL_messageMediaVenue) {
            return "location";
        }
        return "media";
    }

    private static String renderMedia(int account, TLRPC.Message m, File mediaDir) {
        if (m.media == null) {
            return null;
        }
        FileLoader fl = FileLoader.getInstance(account);
        if ((m.media instanceof TLRPC.TL_messageMediaPhoto) && m.media.photo instanceof TLRPC.TL_photo) {
            TLRPC.Photo photo = m.media.photo;
            TLRPC.PhotoSize sizeLarge = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 1280);
            if (sizeLarge == null) {
                return null;
            }
            File f = waitDownloaded(fl, m, () -> fl.loadFile(ImageLocation.getForPhoto(sizeLarge, photo), m, "jpg", FileLoader.PRIORITY_NORMAL, 1));
            if (f == null) {
                return null;
            }
            File dst = new File(mediaDir, m.id + "_photo.jpg");
            if (!copy(f, dst)) {
                return null;
            }
            return "<img src=\"media/" + dst.getName() + "\">";
        } else if ((m.media instanceof TLRPC.TL_messageMediaDocument) && m.media.document instanceof TLRPC.TL_document) {
            TLRPC.Document doc = m.media.document;
            File f = waitDownloaded(fl, m, () -> fl.loadFile(doc, m, FileLoader.PRIORITY_NORMAL, 1));
            if (f == null) {
                return null;
            }
            String ext = "";
            if (doc.file_name != null) {
                int dot = doc.file_name.lastIndexOf('.');
                if (dot > 0) {
                    ext = doc.file_name.substring(dot);
                }
            }
            File dst = new File(mediaDir, m.id + ext);
            if (!copy(f, dst)) {
                return null;
            }
            boolean video = false, audio = false;
            for (int i = 0; i < doc.attributes.size(); i++) {
                TLRPC.DocumentAttribute attr = doc.attributes.get(i);
                if (attr instanceof TLRPC.TL_documentAttributeVideo) {
                    video = true;
                } else if (attr instanceof TLRPC.TL_documentAttributeAudio) {
                    audio = true;
                }
            }
            String caption = doc.file_name != null && !doc.file_name.isEmpty() ? doc.file_name : dst.getName();
            if (video) {
                return "<video controls src=\"media/" + dst.getName() + "\"></video>";
            } else if (audio) {
                return "<audio controls src=\"media/" + dst.getName() + "\"></audio>";
            }
            return "<a class=\"f\" href=\"media/" + dst.getName() + "\">&#128196; " + escape(caption) + "</a>";
        }
        return null;
    }

    private interface Kick {
        void run();
    }

    private static File waitDownloaded(FileLoader fl, TLRPC.Message m, Kick kick) {
        File cached = fl.getPathToMessage(m);
        if (cached != null && cached.exists()) {
            return cached;
        }
        kick.run();
        long deadline = System.currentTimeMillis() + MEDIA_WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(400);
            } catch (InterruptedException ignore) {
                return null;
            }
            File again = fl.getPathToMessage(m);
            if (again != null && again.exists()) {
                return again;
            }
        }
        return null;
    }

    private static boolean copy(File src, File dst) {
        try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    private static String sanitize(String name) {
        if (name == null || name.isEmpty()) {
            return "chat";
        }
        return name.replaceAll("[^a-zA-Z0-9\\u4e00-\\u9fa5 _-]", "_");
    }

    private static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }
}
