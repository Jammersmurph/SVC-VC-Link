// In-process LiveKit transport. Only room grants cross this boundary, never bot credentials.
package main

import "C"
import (
	"encoding/binary"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
	"unsafe"

	"github.com/livekit/protocol/livekit"
	"github.com/livekit/protocol/logger"
	lk "github.com/livekit/server-sdk-go/v2"
	"github.com/livekit/server-sdk-go/v2/e2ee"
	"github.com/livekit/server-sdk-go/v2/e2ee/types"
	"github.com/pion/webrtc/v4"
	"github.com/pion/webrtc/v4/pkg/media"
)

type session struct {
	room         *lk.Room
	mic          *lk.LocalTrack
	in           chan []byte
	out          chan []byte
	done         chan struct{}
	disconnected atomic.Bool
}

var rooms sync.Map
var next atomic.Int64

func userID(identity string) (uint64, error) {
	id, _, ok := strings.Cut(strings.TrimPrefix(identity, "user_"), "_")
	if !ok || !strings.HasPrefix(identity, "user_") {
		return 0, strconv.ErrSyntax
	}
	return strconv.ParseUint(id, 10, 64)
}

func (s *session) read(track *webrtc.TrackRemote, id uint64, dec types.FrameDecryptor) {
	for {
		packet, _, err := track.ReadRTP()
		if err != nil {
			return
		}
		data := packet.Payload
		if dec != nil {
			data, err = dec.DecryptFrame(data)
			if err != nil {
				continue
			}
		}
		if len(data) <= 2 || len(data) > 1500 {
			continue
		}
		frame := make([]byte, len(data)+8)
		binary.BigEndian.PutUint64(frame, id)
		copy(frame[8:], data)
		select {
		case s.in <- frame:
		default:
		}
	}
}

//export FluxJoin
func FluxJoin(url, token, key *C.char, receive C.int) C.longlong {
	s := &session{in: make(chan []byte, 64), out: make(chan []byte, 10), done: make(chan struct{})}
	kp := e2ee.NewExternalKeyProvider()
	encrypted := C.GoString(key) != ""
	opts := &lk.TrackPublicationOptions{Name: "Minecraft", Source: livekit.TrackSource_MICROPHONE}
	var trackOpts []lk.LocalTrackOptions
	if encrypted {
		if kp.SetKeyFromPassphrase(C.GoString(key), 0) != nil {
			return 0
		}
		enc, err := lk.NewFrameEncryptor(kp, lk.CodecOpus)
		if err != nil {
			return 0
		}
		trackOpts = append(trackOpts, lk.WithFrameEncryptor(enc))
		opts.Encryption = livekit.Encryption_GCM
	}
	cb := lk.NewRoomCallback()
	cb.OnDisconnected = func() { s.disconnected.Store(true) }
	ready := make(chan struct{})
	defer close(ready)
	cb.OnTrackSubscribed = func(t *webrtc.TrackRemote, p *lk.RemoteTrackPublication, r *lk.RemoteParticipant) {
		id, err := userID(r.Identity())
		if err != nil || p.Source() != livekit.TrackSource_MICROPHONE || !strings.EqualFold(t.Codec().MimeType, webrtc.MimeTypeOpus) {
			return
		}
		go func() {
			<-ready
			if s.room == nil {
				return
			}
			var dec types.FrameDecryptor
			if p.TrackInfo().GetEncryption() != livekit.Encryption_NONE {
				if !encrypted || p.TrackInfo().GetEncryption() != livekit.Encryption_GCM {
					return
				}
				var err error
				dec, err = lk.NewFrameDecryptor(kp, lk.CodecOpus, s.room.SifTrailer())
				if err != nil {
					return
				}
			}
			s.read(t, id, dec)
		}()
	}
	room, err := lk.ConnectToRoomWithToken(C.GoString(url), C.GoString(token), cb, lk.WithAutoSubscribe(receive != 0), lk.WithLogger(logger.GetDiscardLogger()))
	if err != nil {
		return 0
	}
	mic, err := lk.NewLocalTrack(webrtc.RTPCodecCapability{MimeType: webrtc.MimeTypeOpus, ClockRate: 48000, Channels: 2}, trackOpts...)
	if err != nil {
		room.Disconnect()
		return 0
	}
	if _, err = room.LocalParticipant.PublishTrack(mic, opts); err != nil {
		room.Disconnect()
		return 0
	}
	s.room, s.mic = room, mic
	handle := next.Add(1)
	rooms.Store(handle, s)
	go func() {
		for {
			select {
			case <-s.done:
				return
			case data := <-s.out:
				if s.mic.WriteSample(media.Sample{Data: data, Duration: 20 * time.Millisecond}, nil) != nil {
					s.disconnected.Store(true)
					return
				}
			}
		}
	}()
	return C.longlong(handle)
}

//export FluxSend
func FluxSend(handle C.longlong, buf unsafe.Pointer, n C.int) {
	if v, ok := rooms.Load(int64(handle)); ok && n > 0 && n <= 1500 {
		select {
		case v.(*session).out <- C.GoBytes(buf, n):
		default:
		}
	}
}

//export FluxRead
func FluxRead(handle C.longlong, buf unsafe.Pointer, n C.int) C.int {
	v, ok := rooms.Load(int64(handle))
	if !ok || v.(*session).disconnected.Load() {
		return -1
	}
	select {
	case frame := <-v.(*session).in:
		if len(frame) > int(n) {
			return 0
		}
		return C.int(copy(unsafe.Slice((*byte)(buf), int(n)), frame))
	default:
		return 0
	}
}

//export FluxClose
func FluxClose(handle C.longlong) {
	if v, ok := rooms.LoadAndDelete(int64(handle)); ok {
		s := v.(*session)
		close(s.done)
		go s.room.Disconnect()
	}
}

func main() {}
