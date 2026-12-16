import 'package:get/get.dart';

import '../models/movie.dart';
import '../services/omdb_service.dart';

class DetailsController extends GetxController {
  final String imdbId;
  DetailsController(this.imdbId);

  final OmdbService _service = OmdbService();

  final isLoading = true.obs;
  final errorMessage = RxnString();
  final movie = Rxn<MovieDetails>();

  @override
  void onInit() {
    super.onInit();
    load();
  }

  Future<void> load() async {
    isLoading.value = true;
    errorMessage.value = null;

    try {
      movie.value = await _service.getMovieById(imdbId);
    } on OmdbException catch (e) {
      errorMessage.value = e.message;
    } catch (_) {
      errorMessage.value = 'Could not load movie details';
    } finally {
      isLoading.value = false;
    }
  }
}
