# Discord RPC setup (une seule fois)

1. https://discord.com/developers/applications -> **New Application** -> nom : `Phantom Client`.
2. Copie l'**Application ID** (General Information).
3. **Rich Presence -> Art Assets -> Add Image(s)** : envoie `phantom_logo.png` (ce dossier) et nomme-le exactement `phantom_logo`.
4. Dans le jeu : ClickGUI -> Client -> DiscordRPC -> `ClientId` = ton Application ID.
   (ou remplace `DEFAULT_CLIENT_ID` dans `DiscordRpcModule.java` avant de compiler.)

Discord peut mettre quelques minutes à afficher l'image après l'upload.
