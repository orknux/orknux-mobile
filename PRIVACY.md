# Privacy policy

*Orknux Mobile, the Android app. Last changed 10 November 2026.*

Orknux Mobile is a client for [Orknux](https://github.com/orknux/orknux-server), a platform you or your
organisation run on your own server. The app talks to that server and to nothing else. Its developer runs no
server for it and receives nothing from it: no account, no analytics, no crash reports, no advertising.

## What goes to your Orknux server

Everything you do in the app goes to the server whose address you type when you connect, and only there:

- how you sign in, in whatever way that server asks for it;
- what you write in chats, the files and pictures you send, and your answers to an agent's questions;
- what you change in an agent's settings;
- in voice mode and dictation, when the workspace's own speech models are used, what the microphone hears while
  you are speaking to it.

What happens to it there is decided by whoever runs that server, under their own policy. The app cannot see or
change that.

Most connections use HTTPS. A server on a home network or a VPN may be reached over plain HTTP, which is not
encrypted; the app says so on the sign-in screen when the address is not HTTPS.

## What stays on the phone

- The server's address, your sign-in session, the workspace you last used, and your options. The session is
  encrypted with a key kept in Android's keystore.
- The last twenty chats you opened, so they reopen at once, encrypted with the same key. Signing out deletes them.

The app turns off Android's backup, so none of this is copied to a cloud backup.

## Microphone and camera

The microphone is used only while you are in voice mode or dictating, after you start it. When the workspace has
no speech model of its own, or you choose the phone's, speech is turned into text by the phone's own on-device
recognizer, and read aloud by the phone's text-to-speech engine.

A photo is taken with your phone's camera app, only when you ask for one. Before it is sent, the app turns it
upright, makes it at most 2048 pixels on its longest side, and leaves out its location and the rest of its
metadata. Files and pictures you pick from the phone are sent as they are.

## Children

The app is not meant for children, and collects nothing about anybody itself.

## Changes and questions

A change to this policy is made in this file, and its history is the project's:
<https://github.com/orknux/orknux-mobile/commits/main/PRIVACY.md>. Questions go to
<https://github.com/orknux/orknux-mobile/issues>.
