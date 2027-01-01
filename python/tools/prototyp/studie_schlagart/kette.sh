# Schlagarten der ganzen Kette an den fünf Entwicklungsvideos. OHNE=1: nur neu entscheiden, mit dem, was das Gelenknetz schon gesehen hat
export OMP_NUM_THREADS=1
T=$(cd "$(dirname "$0")/.." && pwd); D=$BALLISTIC_DATEN; X=$D/daten/paket/x; N=$D/neu
eins(){ [ -n "$OHNE" ] || { $T/messlauf.sh $N/$1.json $X/$2.txt >/dev/null 2>&1; python3 $T/haltung.py $N/$1.json $D/daten/$3/v.mp4 $D/modell/gelenke.tflite --finder $D/modell/yolox_nano.onnx --out $N/$1.haltung --teile $5 2>/dev/null >$N/$1.log; }
 $T/messlauf.sh $N/$1.json $X/$2.txt --gesehen=$N/$1.haltung >/dev/null 2>&1; { echo "== $1 $(cat $N/$1.log)"; python3 $T/eval_app.py $N/$1.json --arten $T/pruefdaten/$4_schlagart.json; } > $N/$1.erg; }
if [ -n "$OHNE" ]; then for v in "halle5 halle_5min h5 halle_5min" "hart hartplatz d1 hartplatz_7min" "halle9 halle_9min h9 halle_9min" "ntrp halle_21min_ntrp ntrp halle_21min" "sand17 sand_17min lk sand_17min"; do eins $v 1 & done; wait
else for v in "halle5 halle_5min h5 halle_5min" "hart hartplatz d1 hartplatz_7min" "halle9 halle_9min h9 halle_9min" "ntrp halle_21min_ntrp ntrp halle_21min" "sand17 sand_17min lk sand_17min"; do eins $v 4; done; fi
cat $N/{sand17,halle5,halle9,ntrp,hart}.erg
