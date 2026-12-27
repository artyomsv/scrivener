"""The files of the virus signatures (part 04, section 20.4). The tests lay another list over this file.

clamscan loads each file of the folder that it knows, also one without the signature of the makers, and
one such file can switch a signature off. So the folder must hold exactly these files.
"""

NAMES = ("main.cvd", "daily.cvd", "bytecode.cvd")
DATED = "daily.cvd"  # its date is the date of the whole set
# The first one needs a file with a date. With the second, clamscan loads no other names.
OPTIONS = ("--fail-if-cvd-older-than=7", "--official-db-only=yes")
