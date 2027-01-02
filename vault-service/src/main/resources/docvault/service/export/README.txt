DEUTSCH (English text below)
============================

Dies ist ein Export Ihres Tresors, Stand {time} (UTC).
Version der App: {version}


1. ACHTUNG: DIESE DATEIEN SIND NICHT VERSCHLÜSSELT
--------------------------------------------------

Jede Person, die diese Dateien hat, kann sie lesen. Bewahren Sie sie an
einem sicheren Ort auf, zum Beispiel auf einem verschlüsselten Laufwerk.
Schicken Sie sie nicht per E-Mail. Löschen Sie die ZIP-Dateien im Ordner
"Downloads", wenn Sie sie an einen anderen Ort kopiert haben.


2. WAS DARIN IST
----------------

Teile (ZIP-Dateien) dieses Exports:  {parts}
Originale in allen Teilen:           {originals}
Uploads ohne Original:               {missing}
Dokumente in der Tabelle:            {documents}

Entpacken Sie jeden Teil in einen eigenen Ordner.

originals/            Ihre Dateien, genau so, wie Sie sie hochgeladen haben
data/documents.csv    eine Zeile für jedes Dokument (nur in Teil 1)
data/access-log.csv   Ihr Zugriffsprotokoll, das Neueste zuerst (nur in Teil 1)
export.json           dieselben Zahlen für ein Programm, und jeder Upload
                      ohne Original (nur in Teil 1)
SHA256SUMS            die Prüfsumme jeder anderen Datei dieses Teils
missing.csv           nur da, wenn in diesem Teil ein Original fehlt

Nicht in diesem Export sind: der gelesene Text, die Beträge aus Ihren
Dokumenten, Ihre Erklärungen und Ihre Fragen. Löschen Sie Ihr Konto erst,
wenn Sie das nicht mehr brauchen.


3. WENN EIN ORIGINAL FEHLT
--------------------------

Die Zahl "Uploads ohne Original" oben soll 0 sein. Sonst steht jeder dieser
Uploads in export.json unter "skipped", mit einem dieser Gründe:

virus_found             Die Prüfung hat einen Virus gefunden.
record_content_damaged  Der Eintrag ist beschädigt und öffnet sich nicht.
old_key_missing         Der alte Schlüssel des Eintrags fehlt.
file_damaged            Die Datei ist verloren oder wurde verändert.
not_complete            Die Datei war noch nicht fertig hochgeladen.
after_plan              Die Datei kam erst nach der Vorbereitung des Exports.
deleted                 Der Upload wurde seit der Vorbereitung gelöscht.

Diese Angaben sind vom Anfang von Teil 1. Fehlt ein Original erst später,
dann nennt es missing.csv in seinem Teil. Diese Datei gilt dann.
Bei record_content_damaged, old_key_missing und file_damaged wenden Sie sich
an den Betreiber, bevor Sie etwas löschen.


4. DIE TABELLEN ÖFFNEN (CSV)
----------------------------

LibreOffice: Öffnen Sie die Datei. Wählen Sie im Fenster den Zeichensatz
"Unicode (UTF-8)" und als Trenner nur das Semikolon.
Excel: Ein Doppelklick genügt oft. Steht alles in einer Spalte, dann öffnen
Sie eine leere Tabelle und wählen "Daten", "Aus Text/CSV", Dateiursprung
"65001: Unicode (UTF-8)", Trennzeichen "Semikolon".

Ein ' am Anfang eines Textes ist von der App. Er verhindert, dass die Tabelle
den Text als Formel ausführt. Ein _ steht auch für ein unsichtbares Zeichen.
Alle Zeiten sind UTC.

documents.csv: "part" und "original" nennen den Teil und die Datei. Ist
"original" leer, dann steht der Grund in "original_missing". Sind die Seiten
leer, dann ist das Dokument die ganze Datei. Ist "problem" nicht leer, dann
öffnet sich der Eintrag nicht, und die App kennt weder Namen noch Datei.
Der Stand einer Angabe:

checked                 von Ihnen geprüft
not_checked             von der App gelesen und noch nicht geprüft
unclear                 die App war nicht sicher oder hat nichts gefunden
differs                 ein neueres Lesen hat etwas anderes gefunden


5. DIE DATEIEN PRÜFEN
---------------------

So sehen Sie, ob eine Datei beim Kopieren beschädigt wurde.

Windows: Öffnen Sie den Ordner mit SHA256SUMS im Explorer. Schreiben Sie
powershell in die Adresszeile und drücken Sie Enter. Kopieren Sie diese Zeile
in das neue Fenster und drücken Sie Enter:

{windows}

Jede Zeile soll mit OK beginnen. WRONG heisst: Die Datei ist beschädigt oder
fehlt. Laden Sie dann den Teil noch einmal.

Mac: Öffnen Sie das Programm "Terminal". Schreiben Sie cd und ein Leerzeichen,
ziehen Sie den Ordner mit SHA256SUMS in das Fenster und drücken Sie Enter.
Geben Sie dann diese Zeile ein:

{mac}

Jede Zeile soll mit OK enden.


ENGLISH
=======

This is an export of your vault, as of {time} (UTC).
Version of the app: {version}


1. WARNING: THESE FILES ARE NOT ENCRYPTED
-----------------------------------------

Each person who has these files can read them. Keep them in a safe place, for
example on an encrypted drive. Do not send them by email. Delete the ZIP files
in the folder "Downloads" when you have copied them to another place.


2. WHAT IS IN IT
----------------

Parts (ZIP files) of this export:    {parts}
Originals in all parts:              {originals}
Uploads without an original:         {missing}
Documents in the table:              {documents}

Unpack each part into its own folder.

originals/            your files, exactly as you uploaded them
data/documents.csv    one row for each document (only in part 1)
data/access-log.csv   your access log, the newest first (only in part 1)
export.json           the same numbers for a program, and each upload without
                      an original (only in part 1)
SHA256SUMS            the checksum of each other file of this part
missing.csv           only there when an original is missing in this part

Not in this export are: the text that was read, the amounts of your documents,
your returns and your questions. Delete your account only when you do not need
them any more.


3. WHEN AN ORIGINAL IS MISSING
------------------------------

The number "Uploads without an original" above should be 0. Else each of these
uploads is in export.json under "skipped", with one of these reasons:

virus_found             The check found a virus.
record_content_damaged  The entry is damaged and does not open.
old_key_missing         The old key of the entry is missing.
file_damaged            The file is lost, or it was changed.
not_complete            The file was still on its way to the app.
after_plan              The file came after the export was prepared.
deleted                 The upload was deleted after the export was prepared.

This is how it was at the start of part 1. When an original is missing only
later, missing.csv in its part names it. Then that file is right.
For record_content_damaged, old_key_missing and file_damaged, contact the
operator before you delete anything.


4. OPEN THE TABLES (CSV)
------------------------

LibreOffice: Open the file. In the window, choose the character set
"Unicode (UTF-8)" and only the semicolon as the separator.
Excel: A double click is often enough. If all is in one column, open an empty
workbook and choose "Data", "From Text/CSV", file origin
"65001: Unicode (UTF-8)", delimiter "Semicolon".

A ' at the start of a text comes from the app. It stops the table program from
running the text as a formula. A _ also stands for a sign that nobody sees.
All times are UTC.

documents.csv: "part" and "original" name the part and the file. If "original"
is empty, the reason is in "original_missing". If the pages are empty, the
document is the whole file. If "problem" is not empty, the entry does not open,
and the app knows neither its name nor its file.
The state of a property:

checked                 checked by you
not_checked             read by the app and not checked yet
unclear                 the app was not sure or found nothing
differs                 a newer reading found something else


5. CHECK THE FILES
------------------

This shows if a file was damaged while it was copied.

Windows: Open the folder with SHA256SUMS in the Explorer. Type powershell into
the address bar and press Enter. Copy this line into the new window and press
Enter:

{windows}

Each line should begin with OK. WRONG means: the file is damaged or missing.
Then load the part again.

Mac: Open the program "Terminal". Type cd and a space, drag the folder with
SHA256SUMS into the window and press Enter. Then enter this line:

{mac}

Each line should end with OK.
