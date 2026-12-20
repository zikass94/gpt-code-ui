# SkyDrive Voice

Application Android qui contrôle le téléphone à la voix, inspirée de Skydive.
Vous parlez, l'app lit l'écran, demande à OpenAI quelles actions faire, puis
exécute les taps, défilements, saisies et touches Retour/Accueil.

## Fonctionnement

1. **Écoute** : `SpeechRecognizer` d'Android transcrit votre phrase.
2. **Plan** : le texte et la liste des éléments visibles (texte, boutons, champs)
   sont envoyés à l'API OpenAI (`gpt-4.1-mini`, Chat Completions), qui répond
   avec une liste d'actions JSON.
3. **Action** : `ScreenControlService` (un `AccessibilityService`) exécute
   chaque action avec `dispatchGesture` (taps, défilement) ou les actions globales.

## Points importants

- **Confidentialité** : à chaque commande, le texte de l'écran visible est envoyé à
  OpenAI. Ne l'utilisez pas sur des écrans sensibles (banque, mots de passe).
  La reconnaissance vocale se fait sur l'appareil ou via le service Google, selon le téléphone.
- **Clé API** : stockée en clair dans les préférences de l'app. Pour un usage
  réel, il faudrait la chiffrer (Android Keystore).
- **Accessibilité** : le service doit être activé manuellement dans les réglages
  Accessibilité. Android le signale comme un service qui peut lire et agir à l'écran.
- **Non testé sur un vrai téléphone** : le projet compile (`assembleDebug`), mais
  le comportement à l'écran reste à valider sur votre appareil.

## Compilation

Prérequis : JDK 17, Android SDK (platform 34, build-tools 34.0.0), Gradle 8.x.

```bash
cd android/SkyDriveVoice
echo "sdk.dir=$ANDROID_HOME" > local.properties
gradle :app:assembleDebug
# APK : app/build/outputs/apk/debug/app-debug.apk
```

## Utilisation

1. Installez l'APK et ouvrez **SkyDrive Voice**.
2. Collez votre clé API OpenAI et appuyez sur **Enregistrer la clé**.
3. Appuyez sur **1. Activer le service d'accessibilité** et activez « SkyDrive Voice ».
4. Revenez à l'app et appuyez sur **2. Démarrer l'écoute**, puis autorisez le micro.
5. Parlez : « ouvre les paramètres », « fais défiler vers le bas », « clique sur Wi-Fi ».

Appuyez sur **Arrêter** pour couper l'écoute.

## Structure

```
app/src/main/java/com/example/skydrivevoice/
  MainActivity.kt          écran de réglage, clé API, démarrage
  VoiceController.kt       boucle écoute -> plan -> action
  OpenAiClient.kt          appel OpenAI et parsing du plan JSON
  ScreenControlService.kt  lecture de l'écran, taps, défilement, saisie
app/src/main/res/xml/accessibility_service_config.xml
```
