package com.mentalfrostbyte.jello.managers;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.managers.data.Manager;
import com.mentalfrostbyte.jello.managers.util.account.microsoft.Account;
import com.mentalfrostbyte.jello.managers.util.account.microsoft.BanListener;
import com.mentalfrostbyte.jello.util.client.network.microsoft.ElaraMicrosoftAuth;
import com.mentalfrostbyte.jello.util.system.FileUtil;
import fr.litarvan.openauth.microsoft.MicrosoftAuthenticationException;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;
import team.sdhq.eventBus.EventBus;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;

public class AccountManager extends Manager {
    public ArrayList<Account> accounts = new ArrayList<Account>();
    public File altsFile = new File(Client.getInstance().file + "/alts.json");
    private String email;
    private final BanListener banListener = new BanListener();

    public AccountManager() {
        this.loadAltsFromFile();
    }

    @Override
    public void init() {
        super.init();
        EventBus.register(this.banListener);
    }

    public void updateAccount(Account account) {
        for (int i = 0; i < this.accounts.size(); i++) {
            if (this.sameIdentity(this.accounts.get(i), account)) {
                this.accounts.set(i, account);
                return;
            }
        }

        this.accounts.add(account);
    }

    public void removeAccount(Account account) {
        for (int i = 0; i < this.accounts.size(); i++) {
            if (this.sameIdentity(this.accounts.get(i), account)) {
                this.accounts.remove(i);
                return;
            }
        }
    }

    public boolean containsAccount(Account account) {
        for (Account acc : this.accounts) {
            if (this.sameIdentity(acc, account)) {
                return true;
            }
        }

        return false;
    }

    private boolean sameIdentity(Account first, Account second) {
        if (first == null || second == null) {
            return false;
        }
        String firstUuid = first.getUUID();
        String secondUuid = second.getUUID();
        boolean firstHasUuid = firstUuid != null && !firstUuid.isEmpty() && !"8667ba71-b85a-4004-af54-457a9734eed7".equals(firstUuid);
        boolean secondHasUuid = secondUuid != null && !secondUuid.isEmpty() && !"8667ba71-b85a-4004-af54-457a9734eed7".equals(secondUuid);
        if (firstHasUuid && secondHasUuid && firstUuid.equalsIgnoreCase(secondUuid)) {
            return true;
        }
        return first.getEmail() != null && first.getEmail().equalsIgnoreCase(second.getEmail());
    }

    public Account containsAccount() {
        for (Account var4 : this.accounts) {
            if (var4.getEmail().equals(this.email)) {
                return var4;
            }
        }

        return null;
    }







    public boolean login(Account account) {
        try {
            Session session = Minecraft.getInstance().getSession();
            Session newSession = account.login();
            session.username = newSession.getUsername();
            session.playerID = newSession.getPlayerID();
            session.token = newSession.getToken();
            session.sessionType = newSession.sessionType;
            this.email = account.getEmail();
            return true;
        } catch (MicrosoftAuthenticationException e) {
            return false;
        }
    }


    public boolean updateSelectedEmail(Account account) {
        try {
            account.login();
            this.email = account.getEmail();
            return true;
        } catch (MicrosoftAuthenticationException var5) {
            return false;
        }
    }

    public Account loginWithCookies(String rawCookie) {
        try {
            String code = ElaraMicrosoftAuth.codeFromCookies(normalizeCookie(rawCookie));
            ElaraMicrosoftAuth.MicrosoftTokens tokens = ElaraMicrosoftAuth.tokensFromCode(code);
            ElaraMicrosoftAuth.MinecraftAuth auth =
                    ElaraMicrosoftAuth.completeXboxChain(tokens.accessToken(), tokens.refreshToken());
            Account account = Account.refreshToken(auth);
            if (!this.login(account)) {
                return null;
            }
            this.updateAccount(account);
            this.saveAlts();
            return account;
        } catch (Exception failure) {
            Client.logger.warn("Cookie login failed: " + failure.getMessage());
            return null;
        }
    }

    public Account loginWithAccessToken(String token) {
        try {
            String clean = token == null ? "" : token.trim();
            JsonObject profile = ElaraMicrosoftAuth.minecraftProfile(clean);
            Account account = Account.accessToken(clean, profile);
            if (!this.login(account)) {
                return null;
            }
            this.updateAccount(account);
            this.saveAlts();
            return account;
        } catch (Exception failure) {
            Client.logger.warn("Access token login failed: " + failure.getMessage());
            return null;
        }
    }

    public Account loginWithRefreshToken(String token) {
        try {
            String clean = token == null ? "" : token.trim();
            ElaraMicrosoftAuth.MicrosoftTokens tokens = ElaraMicrosoftAuth.refreshMicrosoft(clean);
            ElaraMicrosoftAuth.MinecraftAuth auth =
                    ElaraMicrosoftAuth.completeXboxChain(tokens.accessToken(), tokens.refreshToken());
            Account account = Account.refreshToken(auth);
            if (!this.login(account)) {
                return null;
            }
            this.updateAccount(account);
            this.saveAlts();
            return account;
        } catch (Exception failure) {
            Client.logger.warn("Refresh token login failed: " + failure.getMessage());
            return null;
        }
    }

    public Account addOfflineAccount(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty()) {
            return null;
        }
        Account account = Account.offline(clean);
        if (!this.login(account)) {
            return null;
        }
        this.updateAccount(account);
        this.saveAlts();
        return account;
    }

    public Account refreshAccount(Account account) {
        if (account == null) {
            return null;
        }
        if (account.getAuthType() == Account.Type.OFFLINE) {
            return account;
        }
        if (account.getAuthType() == Account.Type.ACCESS) {
            return this.loginWithAccessToken(account.getToken());
        }
        return this.loginWithRefreshToken(account.getToken());
    }

    private static String normalizeCookie(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.trim();
        if (cleaned.toLowerCase().startsWith("cookie:")) {
            cleaned = cleaned.substring(7).trim();
        }
        StringBuilder out = new StringBuilder();
        for (String part : cleaned.split("[;\\r\\n]+")) {
            String item = part.trim();
            if (item.isEmpty() || item.indexOf('=') <= 0) {
                continue;
            }
            if (out.length() > 0) {
                out.append("; ");
            }
            out.append(item);
        }
        return out.toString();
    }

    public void removeAccountDirectly(Account var1) {
        this.accounts.remove(var1);
    }

    public ArrayList<Account> getAccounts() {
        return this.accounts;
    }

    public void saveAlts() {
        JsonArray jsonArray = new JsonArray();

        for (Account account : this.accounts) {
            jsonArray.add(account.toJSON());
        }

        JsonObject jsonObject = new JsonObject();
        jsonObject.add("alts", jsonArray);

        try {
            FileUtil.save(jsonObject, new File(Client.getInstance().file + "/alts.json"));
        } catch (IOException | JsonParseException var6) {
            Client.logger.error(var6.getMessage());
        }
    }

    private void loadAltsFromFile() {
        try {
            JsonObject jsonObject = FileUtil.readFile(this.altsFile);
            if (!jsonObject.has("alts")) {
                jsonObject.add("alts", new JsonArray());
            }

            for (Object obj : jsonObject.getAsJsonArray("alts")) {
                this.accounts.add(new Account((JsonObject) obj));
            }
        } catch (IOException e) {
            Client.logger.error(e.getMessage());
        }
    }

    public String getEmail() {
        return this.email;
    }

    public boolean isCurrentAccount(Account account) {
        return this.getEmail() != null
                ? account.getEmail().equals(this.getEmail())
                : account.getKnownName().equals(Minecraft.getInstance().getSession().getUsername());
    }
}
