# tlreplay — chạy lại TLight.Track trên log DENQ

Lấy đúng class `TLight.Track` từ TLight.kt, cho ăn các dòng `DENQ` trong log LANE (Drive LANE_DIAGNOSTICS),
đếm số lần quét "chọn" màu và số lần đèn thực sự HIỆN (cùng điều kiện giữ thẻ như AdasService).

```
./gen.sh ../../app/src/main/java/com/evcarhud/adas/TLight.kt /tmp/r.kt
kotlinc /tmp/r.kt -include-runtime -d /tmp/r.jar
java -jar /tmp/r.jar lane-0.1.197-....txt [out.csv]
```
Giới hạn: log chỉ ghi tối đa 1 dòng DENQ/giây và tối đa vài đèn mỗi dòng (toạ độ làm tròn 1%),
nên đây là ước lượng bi quan, không thay được chạy lại video thật.
