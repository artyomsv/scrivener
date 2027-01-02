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
Einträge, die sich nicht öffnen:     {unopened}

Die ZIP-Dateien heissen export-1.zip, export-2.zip und so weiter. Entpacken Sie
jeden Teil in einen eigenen Ordner. Alle Teile müssen aus derselben Vorbereitung
sein. Haben Sie den Export noch einmal vorbereitet, dann laden Sie alle Teile
neu. Sonst passen die Nummern nicht zusammen.

originals/            Ihre Dateien, genau so, wie Sie sie hochgeladen haben
data/documents.csv    eine Zeile für jedes Dokument (nur in Teil 1)
data/vault.csv        der Tresor, die Personen, die Jahre, die Namen der
                      Schlüssel und mehr, siehe Abschnitt 4 (nur in Teil 1)
data/vault.json       dasselbe für ein Programm (nur in Teil 1)
data/access-log.csv   Ihr Zugriffsprotokoll, das Neueste zuerst (nur in Teil 1)
export.json           dieselben Zahlen für ein Programm, und jeder Upload
                      ohne Original (nur in Teil 1)
SHA256SUMS            die Prüfsumme jeder anderen Datei dieses Teils
missing.csv           nur da, wenn in diesem Teil ein Original fehlt

Der Name jedes Originals beginnt mit einer Nummer. Die Nummern gehen über alle
Teile, von 00001 an und ohne Lücke. Eine Nummer, die es in keinem Ordner gibt,
steht in missing.csv des Teils.
Ein sehr langer Dateiname ist gekürzt, und ein _ steht für ein Zeichen, das
nicht erlaubt ist. Haben Sie das Dokument umbenannt, dann steht der ganze alte
Name in keiner Datei.

NICHT in diesem Export sind:

- der gelesene Text, die Beträge aus Ihren Dokumenten und die Stellen auf den
  Seiten
- Ihre Erklärungen und Ihre Fragen
- wie weit das Lesen eines Uploads ist, zum Beispiel ob es nicht gelungen ist
  und welche Seiten niemand lesen konnte
- der Name und die E-Mail-Adresse Ihrer Anmeldung und Ihre Einstellungen

Schreiben Sie auf, was Sie davon noch brauchen. Löschen Sie Ihr Konto erst
danach.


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

Sehen Sie in jedem Teil nach, ob es eine Datei missing.csv gibt, auch wenn die
Zahl oben 0 ist. Teil 1 weiss nicht alles über die Dateien der anderen Teile.
Was in missing.csv steht, fehlt, und dann gilt diese Datei.
Bei record_content_damaged, old_key_missing und file_damaged wenden Sie sich
an den Betreiber, bevor Sie etwas löschen.

Auch die Zahl "Einträge, die sich nicht öffnen" oben soll 0 sein. Sonst steht
in documents.csv oder vault.csv bei jedem solchen Eintrag in der Spalte
"problem" record_content_damaged oder old_key_missing, und "document" oder
"record" ist seine ID. Wenden Sie sich auch dann an den Betreiber, bevor Sie
etwas löschen. Die anderen Einträge sind davon nicht betroffen, mit einer
Ausnahme:

Alle Personen gehören zum Eintrag des Tresors. Steht ein Problem bei "Tresor",
dann fehlen auch die Namen, Rollen und Geburtsjahre aller Personen. vault.csv
hat dann nur die IDs der Personen, die bei einem Dokument stehen. Diese Liste
kann zu kurz sein, und die Zahl oben zählt die Personen nicht.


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
öffnet sich der Eintrag nicht, und die App kennt weder Namen noch Datei. Auch
Typ, Person, Jahr und die anderen Angaben fehlen dann.
Kennt die App den Namen einer Person oder eines Typs nicht, dann steht dort
eine ID.
Zwei Personen können denselben Namen haben. "person_id" sagt, welche es ist. In
vault.csv steht dieselbe ID bei der Person in der Spalte "record".
Der Stand einer Angabe:

checked                 von Ihnen geprüft
not_checked             von der App gelesen und noch nicht geprüft
unclear                 die App war nicht sicher oder hat nichts gefunden
differs                 ein neueres Lesen hat etwas anderes gefunden. In der
                        Tabelle steht nur der bisherige Wert, und der neuere
                        steht in vault.csv

Ist eine Angabe leer und ihr Stand checked, dann haben Sie gesagt, dass es keine
gibt. Ist auch der Stand leer, dann wurde noch nichts gelesen.

vault.csv: eine Zeile für jede Angabe. "text_de" sagt, was es ist, "name" sagt,
wozu es gehört, und "value" ist der Wert. Darin sind:

- der Name und der Ort Ihres Tresors
- die Liste der Personen mit Name, Rolle und Geburtsjahr
- die Jahre, die Sie angelegt haben, und was Sie dort als nicht nötig markiert
  haben. "value" ist dann die ID, die das Papier in der App hat
- die Namen, die Sie Ihren Schlüsseln gegeben haben, und die Nummer auf dem
  Blatt. Kein Schlüssel ist darin, und nichts davon öffnet einen Tresor
- der neuere Wert, wenn in documents.csv "differs" steht
- ob zwei Dokumente dasselbe Papier sind, und was Sie dazu entschieden haben.
  "value" ist dann das Dokument, das zuerst da war

"record" ist die ID. In einer Zeile über ein Dokument ist es die ID aus
documents.csv. Ist "value" der Name eines Dokuments, einer Person oder eines
Typs, dann ist "value_id" die ID davon, denn zwei können denselben Namen haben.
Kennt die App diesen Namen nicht, dann steht die ID auch in "value".
vault.json hat dieselben Angaben und IDs und etwas mehr: auch, warum die App
nach zwei gleichen Papieren gefragt hat, und ob Sie den Wert vor einem neueren
schon geprüft hatten.


access-log.csv: "text_de" und "text_en" sagen, was geschehen ist. Jede Datei,
die Sie in den letzten 12 Monaten hochgeladen haben, hat eine Zeile "Datei
gespeichert" in "text_de". Dort ist "record" die ID des Uploads. In einer Zeile
über ein Dokument ist es die ID aus documents.csv. Ein gelöschtes Dokument steht
nicht mehr in documents.csv.


5. DIE DATEIEN PRÜFEN
---------------------

So sehen Sie, ob eine Datei beim Kopieren beschädigt wurde.

Windows: Öffnen Sie den Ordner mit SHA256SUMS im Explorer. Schreiben Sie
powershell in die Adresszeile und drücken Sie Enter. Kopieren Sie diese Zeile
in das neue Fenster und drücken Sie Enter:

{windows}

Jede Zeile soll mit OK beginnen. WRONG heisst: Die Datei ist beschädigt oder
fehlt. Laden Sie dann den Teil noch einmal. Fehlt eine Datei, dann zeigt
Windows zuerst eine rote Meldung mit mehreren Zeilen. Der Befehl läuft
trotzdem weiter.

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
Entries that do not open:            {unopened}

The ZIP files are called export-1.zip, export-2.zip and so on. Unpack each part
into its own folder. All parts must come from the same preparation. If you
prepared the export again, load all parts again. Else the numbers do not fit
together.

originals/            your files, exactly as you uploaded them
data/documents.csv    one row for each document (only in part 1)
data/vault.csv        the vault, the persons, the years, the names of the keys
                      and more, see section 4 (only in part 1)
data/vault.json       the same for a program (only in part 1)
data/access-log.csv   your access log, the newest first (only in part 1)
export.json           the same numbers for a program, and each upload without
                      an original (only in part 1)
SHA256SUMS            the checksum of each other file of this part
missing.csv           only there when an original is missing in this part

The name of each original begins with a number. The numbers go on over all
parts, from 00001 and without a gap. A number that is in no folder is in
missing.csv of its part.
A very long file name is cut, and a _ stands for a sign that is not allowed. If
you renamed the document, the whole old name is in no file.

NOT in this export are:

- the text that was read, the amounts of your documents and the places on the
  pages
- your returns and your questions
- how far the reading of an upload is, for example if it failed and which pages
  nobody could read
- the name and the email address of your login, and your settings

Write down what you still need of this. Delete your account only after that.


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

Look for a file missing.csv in each part, also when the number above is 0.
Part 1 does not know everything about the files of the other parts. What
missing.csv names is missing, and then that file is right.
For record_content_damaged, old_key_missing and file_damaged, contact the
operator before you delete anything.

The number "Entries that do not open" above should be 0 too. Else each of these
entries has record_content_damaged or old_key_missing in the column "problem" of
documents.csv or vault.csv, and "document" or "record" is its ID. Contact the
operator also then, before you delete anything. The other entries are not
affected, with one exception:

All persons belong to the entry of the vault. If "Vault" has a problem, the
names, roles and birth years of all persons are missing too. vault.csv then has
only the IDs of the persons that a document names. This list can be too short,
and the number above does not count the persons.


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
and the app knows neither its name nor its file. Its type, person, year and the
other properties are missing too.
If the app does not know the name of a person or of a type, an ID stands there.
Two persons can have the same name. "person_id" says which one it is. In
vault.csv, the row of the person has the same ID in the column "record".
The state of a property:

checked                 checked by you
not_checked             read by the app and not checked yet
unclear                 the app was not sure or found nothing
differs                 a newer reading found something else. The table has only
                        the value from before, and the newer one is in vault.csv

If a property is empty and its state is checked, you said that there is none. If
the state is empty too, nothing was read yet.

vault.csv: one row for each fact. "text_en" says what it is, "name" says what it
belongs to, and "value" is the value. It has:

- the name and the place of your vault
- the list of persons with name, role and birth year
- the years that you added, and what you marked there as not needed. "value" is
  then the ID that the paper has in the app
- the names that you gave to your keys, and the number on the sheet. No key is in
  it, and nothing of it opens a vault
- the newer value, when documents.csv says "differs"
- if two documents are the same paper, and what you decided about it. "value" is
  then the document that was there first

"record" is the ID. In a row about a document it is the ID of documents.csv.
If "value" is the name of a document, a person or a type, "value_id" is its ID,
because two can have the same name. If the app does not know this name, the ID
stands in "value" too.
vault.json has the same facts and IDs, and a little more: also why the app asked
about two equal papers, and if you had checked the value before a newer one.


access-log.csv: "text_de" and "text_en" say what happened. Each file that you
uploaded in the last 12 months has a line "File stored" in "text_en". There,
"record" is the ID of the upload. In a line about a document it is the ID of
documents.csv. A document that you deleted is no longer in documents.csv.


5. CHECK THE FILES
------------------

This shows if a file was damaged while it was copied.

Windows: Open the folder with SHA256SUMS in the Explorer. Type powershell into
the address bar and press Enter. Copy this line into the new window and press
Enter:

{windows}

Each line should begin with OK. WRONG means: the file is damaged or missing.
Then load the part again. If a file is missing, Windows first shows a red
message of several lines. The command still goes on.

Mac: Open the program "Terminal". Type cd and a space, drag the folder with
SHA256SUMS into the window and press Enter. Then enter this line:

{mac}

Each line should end with OK.
